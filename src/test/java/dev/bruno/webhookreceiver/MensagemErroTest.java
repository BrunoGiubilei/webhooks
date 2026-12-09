package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import tools.jackson.databind.ObjectMapper;

class MensagemErroTest {

    @Test
    void payloadInvalidoMantemAMensagemDeNegocio() {
        String texto = MensagemErro.descrever(new PayloadInvalidoException("sku obrigatorio"));

        assertThat(texto).isEqualTo("PAYLOAD_INVALIDO: sku obrigatorio");
    }

    @Test
    void regraDeNegocioMantemAMensagem() {
        String texto = MensagemErro.descrever(
                new RegraDeNegocioException("saldo ficaria negativo (saldo=5, saida=10)"));

        assertThat(texto).isEqualTo(
                "REGRA_DE_NEGOCIO: saldo ficaria negativo (saldo=5, saida=10)");
    }

    @Test
    void desembrulhaAExcecaoDoSpringKafka() {
        // O recoverer recebe o embrulho, nao a excecao que o handler lancou.
        var embrulho = new ListenerExecutionFailedException("Listener failed",
                new IllegalStateException("falha simulada"));

        assertThat(MensagemErro.descrever(embrulho)).startsWith("FALHA_SIMULADA:");
    }

    @Test
    void conflitoDeDadosNaoVazaOSQL() {
        var erro = new DataIntegrityViolationException(
                "PreparedStatementCallback; SQL [INSERT INTO segredo ...]; duplicate key");

        String texto = MensagemErro.descrever(erro);

        assertThat(texto).startsWith("CONFLITO_DE_DADOS:");
        assertThat(texto).doesNotContain("SQL", "duplicate key", "PreparedStatement");
    }

    @Test
    void erroDesconhecidoNaoVazaAMensagemOriginal() {
        var erro = new NullPointerException("campo sigiloso em dev.bruno.webhookreceiver.X");

        String texto = MensagemErro.descrever(erro);

        assertThat(texto).startsWith("ERRO_INTERNO:");
        assertThat(texto).doesNotContain("NullPointerException", "sigiloso", "dev.bruno");
    }

    @Test
    void jsonInvalidoInformaAPosicaoDoParser() {
        Throwable erro = null;
        try {
            new ObjectMapper().readTree("{\"campo\": }");
        } catch (Exception capturado) {
            erro = capturado;
        }

        String texto = MensagemErro.jsonInvalido(erro);

        assertThat(texto).startsWith("body nao e JSON valido");
        assertThat(texto).contains("linha 1", "coluna");
    }
}
