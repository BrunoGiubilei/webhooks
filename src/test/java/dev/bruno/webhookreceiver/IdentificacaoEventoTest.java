package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;

class IdentificacaoEventoTest {

    private static Headers headers(String... pares) {
        var headers = new RecordHeaders();
        for (int i = 0; i < pares.length; i += 2) {
            headers.add(pares[i], pares[i + 1].getBytes(UTF_8));
        }
        return headers;
    }

    @Test
    void usaOsHeaders_mesmoComUnderlineNaEmpresa() {
        var id = IdentificacaoEvento.de(
                headers("empresa", "empresa_A", "erp", "PROTHEUS", "evento", "NOTA_FISCAL"),
                "empresa_A_PROTHEUS_NOTA_FISCAL");

        assertThat(id).isEqualTo(new IdentificacaoEvento("empresa_A", "PROTHEUS", "NOTA_FISCAL"));
    }

    @Test
    void semHeaders_caiNaChaveLimitadaA3Partes() {
        var id = IdentificacaoEvento.de(new RecordHeaders(), "empresaX_PROTHEUS_NOTA_FISCAL");

        assertThat(id).isEqualTo(new IdentificacaoEvento("empresaX", "PROTHEUS", "NOTA_FISCAL"));
    }

    @Test
    void headersParciais_ignoramTudoECaemNaChaveInteira() {
        // Misturar fontes com chave ambigua daria valor errado: ou os 3 headers, ou a chave.
        var id = IdentificacaoEvento.de(
                headers("empresa", "empresa_A"), "empresaX_PROTHEUS_VENDAS");

        assertThat(id).isEqualTo(new IdentificacaoEvento("empresaX", "PROTHEUS", "VENDAS"));
    }

    @Test
    void chaveForaDoFormatoSemHeaders_estouraComMensagemClara() {
        assertThatThrownBy(() -> IdentificacaoEvento.de(new RecordHeaders(), "sem-formato"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sem headers");
    }
}
