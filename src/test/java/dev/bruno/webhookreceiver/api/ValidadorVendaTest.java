package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.bruno.webhookreceiver.WebhookProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class ValidadorVendaTest {

    private static final String CPF = "529.982.247-25";

    private static final String VENDA_OK = """
            {"numero":"P-1","deposito":"01","cliente":"Fulano",
             "clienteDocumento":"%s","itens":[{"sku":"QM-500","quantidade":2}]}
            """.formatted(CPF);

    private final ObjectMapper json = new ObjectMapper();

    private ValidadorVenda validador(boolean exigirClienteFinal) {
        return new ValidadorVenda(json,
                new WebhookProperties("segredo", new WebhookProperties.Retry(1000, 2),
                        new WebhookProperties.Assinatura(true, 300),
                        new WebhookProperties.Publicacao(5000), false,
                        new WebhookProperties.Vendas(exigirClienteFinal)));
    }

    @Test
    void vendaCompletaComDocumentoValido_passa() {
        assertThatCode(() -> validador(false).validar("VENDAS", VENDA_OK))
                .doesNotThrowAnyException();
    }

    @Test
    void eventoQueNaoEVendas_naoEValidado() {
        assertThatCode(() -> validador(true).validar("ESTOQUE", "nao e json"))
                .doesNotThrowAnyException();
    }

    @Test
    void documentoInvalido_retorna422() {
        String body = VENDA_OK.replace(CPF, "111.111.111-11");
        assertThatThrownBy(() -> validador(false).validar("VENDAS", body))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_ENTITY))
                .hasMessageContaining("clienteDocumento invalido");
    }

    @Test
    void clienteIdSemDocumento_retorna422() {
        String body = """
                {"numero":"P-1","deposito":"01","clienteId":"ERP-99",
                 "itens":[{"sku":"QM-500","quantidade":2}]}
                """;
        assertThatThrownBy(() -> validador(false).validar("VENDAS", body))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_ENTITY))
                .hasMessageContaining("clienteId exige clienteDocumento");
    }

    @Test
    void modoEstrito_semDocumento_retorna422() {
        String body = """
                {"numero":"P-1","deposito":"01","cliente":"Fulano",
                 "itens":[{"sku":"QM-500","quantidade":2}]}
                """;
        assertThatThrownBy(() -> validador(true).validar("VENDAS", body))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_ENTITY))
                .hasMessageContaining("modo estrito");
    }

    @Test
    void contratoIncompleto_retorna422() {
        assertThatThrownBy(() -> validador(false).validar("VENDAS", "{\"numero\":\"P-1\"}"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_ENTITY))
                .hasMessageContaining("deposito");
        assertThatThrownBy(() -> validador(false).validar("VENDAS", "sem json"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_ENTITY))
                .hasMessageContaining("JSON valido");
    }
}
