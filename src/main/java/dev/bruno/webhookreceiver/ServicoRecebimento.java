package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Caminho único de entrada de um evento: resolve o segredo da integração, confere
 * (ou gera) a assinatura HMAC-SHA256 e publica no Kafka com a chave
 * {@code empresa_erp_evento}.
 *
 * <p>A assinatura tem duas versões: a <b>v2</b> (atual) cobre empresa, ERP,
 * evento, timestamp e body; a <b>v1</b> (legada) cobria só o body e segue aceita
 * enquanto {@code webhook.assinatura.aceitar-v1} for true e as integrações
 * migram.
 *
 * <p>Duas portas usam este serviço:
 * <ul>
 *   <li>o receptor externo ({@code POST /webhooks}): o ERP manda o body, os
 *       headers e a assinatura que calculou com o segredo compartilhado;</li>
 *   <li>a API do console ({@code POST /api/webhooks}): o usuário já foi
 *       autenticado pelo Spring Security e a API assina com o segredo da
 *       integração, que nunca sai do servidor.</li>
 * </ul>
 */
@Service
public class ServicoRecebimento {

    /** Versão atual da assinatura; o receptor aceita v1 enquanto a migração dura. */
    public static final String VERSAO_ASSINATURA_V2 = "v2";
    public static final String VERSAO_ASSINATURA_V1 = "v1";

    /** Por que um evento foi ou não aceito. Cada porta mapeia para o seu HTTP. */
    public enum Resultado {
        ACEITO,
        SEGREDO_DESCONHECIDO,
        ASSINATURA_INVALIDA,
        /** v2 sem timestamp ou fora da janela anti-replay. */
        ASSINATURA_EXPIRADA,
        /** O Kafka não confirmou a entrega dentro do timeout: o cliente deve reenviar. */
        INDISPONIVEL
    }

    private final KafkaTemplate<String, String> kafka;
    private final SegredoService segredos;
    private final WebhookProperties props;

    public ServicoRecebimento(KafkaTemplate<String, String> kafka, SegredoService segredos,
            WebhookProperties props) {
        this.kafka = kafka;
        this.segredos = segredos;
        this.props = props;
    }

    /**
     * Porta do ERP: só publica se a assinatura recebida confere com o segredo.
     * Na v2 o timestamp precisa estar dentro da janela; na v1 só entra se
     * {@code webhook.assinatura.aceitar-v1}.
     */
    public Resultado receber(String empresa, String erp, String evento, Long timestamp,
            String versao, String body, String assinatura) {
        var segredo = segredos.buscar(empresa, erp);
        if (segredo.isEmpty()) {
            return Resultado.SEGREDO_DESCONHECIDO;
        }
        String esperada;
        if (VERSAO_ASSINATURA_V2.equalsIgnoreCase(versao)) {
            if (timestamp == null || expirado(timestamp)) {
                return Resultado.ASSINATURA_EXPIRADA;
            }
            esperada = assinar(segredo.get(), empresa, erp, evento, timestamp, body);
        } else if (VERSAO_ASSINATURA_V1.equalsIgnoreCase(versao) && props.assinatura().aceitarV1()) {
            esperada = assinar(segredo.get(), body);
        } else {
            return Resultado.ASSINATURA_INVALIDA;
        }
        return validarEPublicar(esperada, empresa, erp, evento, body, assinatura);
    }

    /**
     * Porta do console: a API assina a v2 com o timestamp de agora (o usuário
     * não conhece o segredo) e segue pelo mesmo caminho de validação/publicação.
     */
    public Resultado enviar(String empresa, String erp, String evento, String body) {
        var segredo = segredos.buscar(empresa, erp);
        if (segredo.isEmpty()) {
            return Resultado.SEGREDO_DESCONHECIDO;
        }
        long timestamp = Instant.now().getEpochSecond();
        String assinatura = assinar(segredo.get(), empresa, erp, evento, timestamp, body);
        return validarEPublicar(assinatura, empresa, erp, evento, body, assinatura);
    }

    private Resultado validarEPublicar(String esperada, String empresa, String erp,
            String evento, String body, String assinatura) {
        // Comparação em tempo constante: não vaza quanto do prefixo já bateu.
        if (!MessageDigest.isEqual(esperada.getBytes(UTF_8), assinatura.getBytes(UTF_8))) {
            return Resultado.ASSINATURA_INVALIDA;
        }
        if (!publicar(empresa, erp, evento, body)) {
            return Resultado.INDISPONIVEL;
        }
        return Resultado.ACEITO;
    }

    /** Janela simétrica: timestamp muito no passado (replay) ou no futuro (relógio errado) falha. */
    private boolean expirado(long timestamp) {
        long agora = Instant.now().getEpochSecond();
        return Math.abs(agora - timestamp) > props.assinatura().janelaSegundos();
    }

    /**
     * A chave continua {@code empresa_erp_evento} (decide a partição = ordem por
     * chave), mas empresa/ERP/evento também vão nos headers: o consumidor não
     * precisa desmontar a chave, que é ambígua quando o nome tem "_".
     *
     * <p>Espera o ack do broker antes de devolver true (o produtor já é
     * {@code acks=all} + idempotente): só assim o 202 é uma promessa verdadeira.
     * Se o timeout estourar mas o envio completar depois, o reenvio do ERP
     * duplica — e a idempotência do consumidor absorve.
     */
    private boolean publicar(String empresa, String erp, String evento, String body) {
        var headers = new RecordHeaders();
        headers.add("empresa", empresa.getBytes(UTF_8));
        headers.add("erp", erp.getBytes(UTF_8));
        headers.add("evento", evento.getBytes(UTF_8));
        try {
            kafka.send(new ProducerRecord<String, String>(
                    "webhooks", null, empresa + "_" + erp + "_" + evento, body, headers))
                    .get(props.publicacao().timeoutMs(), TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException erro) {
            // Preserva o sinal de interrupção (o shutdown gracioso depende dele).
            Thread.currentThread().interrupt();
            System.out.printf("publicacao interrompida: %s/%s/%s%n", empresa, erp, evento);
            return false;
        } catch (TimeoutException erro) {
            System.out.printf("timeout (%d ms) sem ack do Kafka%n", props.publicacao().timeoutMs());
            return false;
        } catch (ExecutionException erro) {
            System.out.printf("falha ao publicar no Kafka: %s%n", causa(erro));
            return false;
        } catch (RuntimeException erro) {
            // send() pode estourar síncrono (metadata indisponível após max.block.ms).
            System.out.printf("falha ao publicar no Kafka: %s%n", erro.getMessage());
            return false;
        }
    }

    private static String causa(Throwable erro) {
        Throwable causa = erro.getCause() != null ? erro.getCause() : erro;
        return causa.getMessage();
    }

    /** HmacSHA256 sempre existe na JRE; falhar aqui é bug de ambiente, não de negócio. */
    private static String assinar(String segredo, String body) {
        try {
            return AssinaturaHmac.assinar(segredo, body);
        } catch (Exception erro) {
            throw new IllegalStateException("HmacSHA256 indisponivel", erro);
        }
    }

    private static String assinar(String segredo, String empresa, String erp, String evento,
            long timestamp, String body) {
        try {
            return AssinaturaHmac.assinar(segredo, empresa, erp, evento, timestamp, body);
        } catch (Exception erro) {
            throw new IllegalStateException("HmacSHA256 indisponivel", erro);
        }
    }
}
