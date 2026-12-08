package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import org.apache.kafka.common.header.Headers;

/**
 * Empresa/ERP/evento de uma mensagem, lidos dos headers do Kafka.
 *
 * <p>O header é a fonte correta: a chave {@code empresa_erp_evento} é ambígua
 * quando um dos valores contém "_". Mensagens antigas do tópico não têm
 * headers, então a chave continua valendo como fallback (split limitado a 3
 * porque o evento pode ter "_", ex.: NOTA_FISCAL).
 *
 * <p>Ou usa os três headers, ou a chave inteira: misturar as fontes com uma
 * chave ambígua daria valor errado (ex.: empresa com "_" desloca o split).
 */
record IdentificacaoEvento(String empresa, String erp, String evento) {

    static IdentificacaoEvento de(Headers headers, String chave) {
        String empresa = header(headers, "empresa");
        String erp = header(headers, "erp");
        String evento = header(headers, "evento");
        if (empresa != null && erp != null && evento != null) {
            return new IdentificacaoEvento(empresa, erp, evento);
        }
        return daChave(chave);
    }

    private static IdentificacaoEvento daChave(String chave) {
        String[] partes = String.valueOf(chave).split("_", 3);
        if (partes.length < 3) {
            throw new IllegalArgumentException(
                    "mensagem sem headers empresa/erp/evento e com chave fora do formato: " + chave);
        }
        return new IdentificacaoEvento(partes[0], partes[1], partes[2]);
    }

    private static String header(Headers headers, String nome) {
        var header = headers.lastHeader(nome);
        return header == null ? null : new String(header.value(), UTF_8);
    }
}
