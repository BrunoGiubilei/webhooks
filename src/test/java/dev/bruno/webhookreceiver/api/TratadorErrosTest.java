package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.server.ResponseStatusException;

class TratadorErrosTest {

    private final TratadorErros tratador = new TratadorErros();

    @Test
    void responseStatusViraErroApiComOMesmoStatus() {
        var resposta = tratador.tratar(new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY, "clienteDocumento invalido"));

        assertThat(resposta.getStatusCode().value()).isEqualTo(422);
        assertThat(resposta.getBody().status()).isEqualTo(422);
        assertThat(resposta.getBody().mensagem()).isEqualTo("clienteDocumento invalido");
    }

    @Test
    void excecaoInesperadaVira500SemVazarDetalhe() {
        var resposta = tratador.tratarInesperado(
                new IllegalStateException("SQL: select senha from usuario"));

        assertThat(resposta.getStatusCode().value()).isEqualTo(500);
        assertThat(resposta.getBody().mensagem())
                .doesNotContain("SQL", "senha", "IllegalStateException");
    }

    @Test
    void erroHttpDoSpringMantemOStatus() {
        var resposta = tratador.tratarInesperado(
                new HttpRequestMethodNotSupportedException("TRACE"));

        assertThat(resposta.getStatusCode().value()).isEqualTo(405);
        assertThat(resposta.getBody().mensagem()).contains("metodo HTTP");
    }

    @Test
    void parametroAusenteVira400ComONome() {
        var resposta = tratador.tratarParametroAusente(
                new MissingServletRequestParameterException("limite", "int"));

        assertThat(resposta.getStatusCode().value()).isEqualTo(400);
        assertThat(resposta.getBody().mensagem()).contains("limite");
    }

    @Test
    void conflitoDeDadosVira409SemSQL() {
        var resposta = tratador.tratarConflitoDeDados(
                new DataIntegrityViolationException(
                        "duplicate key value violates unique constraint"));

        assertThat(resposta.getStatusCode().value()).isEqualTo(409);
        assertThat(resposta.getBody().mensagem()).doesNotContain("duplicate key");
    }
}
