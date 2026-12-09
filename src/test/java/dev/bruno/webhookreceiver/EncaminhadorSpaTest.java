package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EncaminhadorSpaTest {

    private static final String HTML = "text/html,application/xhtml+xml,*/*;q=0.8";

    @Test
    void navegacaoDoNavegadorEmRotaDaSpaEhEncaminhada() {
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/", HTML)).isTrue();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/recebidos", HTML)).isTrue();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/clientes-finais", HTML)).isTrue();
    }

    @Test
    void apiActuatorWebhooksSwaggerEArquivosNaoSaoEncaminhados() {
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/api/eventos", HTML)).isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/api", HTML)).isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/actuator/health", HTML)).isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/webhooks", HTML)).isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/v3/api-docs", HTML)).isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/swagger-ui/index.html", HTML)).isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/assets/index.js", HTML)).isFalse();
    }

    @Test
    void outrasCondicoesNaoSaoNavegacao() {
        // POST de webhook nao e navegacao, mesmo sem Accept.
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("POST", "/recebidos", HTML)).isFalse();
        // Cliente de API manda Accept de JSON, nao de HTML.
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/recebidos", "application/json"))
                .isFalse();
        assertThat(EncaminhadorSpa.ehNavegacaoParaSpa("GET", "/recebidos", null)).isFalse();
    }
}
