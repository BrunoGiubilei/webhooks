package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Caminho único de entrada de um evento: resolve o segredo do cliente, confere
 * (ou gera) a assinatura HMAC-SHA256 e publica no Kafka com a chave
 * {@code empresa_erp_evento}.
 *
 * <p>Duas portas usam este serviço:
 * <ul>
 *   <li>o receptor externo ({@code POST /webhooks}): o ERP manda o body e a
 *       assinatura que calculou com o segredo compartilhado;</li>
 *   <li>a API do console ({@code POST /api/webhooks}): o usuário já foi
 *       autenticado pelo Spring Security e a API assina com o segredo do
 *       cliente, que nunca sai do servidor.</li>
 * </ul>
 */
@Service
public class ServicoRecebimento {

    /** Por que um evento foi ou não aceito. Cada porta mapeia para o seu HTTP. */
    public enum Resultado {
        ACEITO,
        SEGREDO_DESCONHECIDO,
        ASSINATURA_INVALIDA
    }

    private final KafkaTemplate<String, String> kafka;
    private final SegredoService segredos;

    public ServicoRecebimento(KafkaTemplate<String, String> kafka, SegredoService segredos) {
        this.kafka = kafka;
        this.segredos = segredos;
    }

    /** Porta do ERP: só publica se a assinatura recebida confere com o segredo. */
    public Resultado receber(
            String empresa, String erp, String evento, String body, String assinatura) {
        var segredo = segredos.buscar(empresa, erp);
        if (segredo.isEmpty()) {
            return Resultado.SEGREDO_DESCONHECIDO;
        }
        return validarEPublicar(segredo.get(), empresa, erp, evento, body, assinatura);
    }

    /**
     * Porta do console: a API assina no lugar do usuário (que não conhece o
     * segredo) e segue pelo mesmo caminho de validação e publicação do ERP.
     */
    public Resultado enviar(String empresa, String erp, String evento, String body) {
        var segredo = segredos.buscar(empresa, erp);
        if (segredo.isEmpty()) {
            return Resultado.SEGREDO_DESCONHECIDO;
        }
        String assinatura = assinar(segredo.get(), body);
        return validarEPublicar(segredo.get(), empresa, erp, evento, body, assinatura);
    }

    private Resultado validarEPublicar(
            String segredo, String empresa, String erp, String evento, String body, String assinatura) {
        String esperada = assinar(segredo, body);
        // Comparação em tempo constante: não vaza quanto do prefixo já bateu.
        if (!MessageDigest.isEqual(esperada.getBytes(UTF_8), assinatura.getBytes(UTF_8))) {
            return Resultado.ASSINATURA_INVALIDA;
        }
        kafka.send("webhooks", empresa + "_" + erp + "_" + evento, body);
        return Resultado.ACEITO;
    }

    /** HmacSHA256 sempre existe na JRE; falhar aqui é bug de ambiente, não de negócio. */
    private static String assinar(String segredo, String body) {
        try {
            return AssinaturaHmac.assinar(segredo, body);
        } catch (Exception erro) {
            throw new IllegalStateException("HmacSHA256 indisponivel", erro);
        }
    }
}
