package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {

    private static final String BODY = "{\"produto\":\"X\"}";
    private static final long TIMESTAMP = 1_700_000_000L;

    @Mock
    private ServicoRecebimento recebimento;

    private WebhookController controller;

    @BeforeEach
    void preparar() {
        controller = new WebhookController(recebimento);
    }

    @Test
    void eventoAceito_retorna202() {
        when(recebimento.receber(
                "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY, "assinatura"))
                .thenReturn(ServicoRecebimento.Resultado.ACEITO);

        ResponseEntity<Void> resposta = controller.receber(
                "assinatura", "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void assinaturaInvalida_retorna401() {
        when(recebimento.receber(
                "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY, "assinatura-falsa"))
                .thenReturn(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);

        ResponseEntity<Void> resposta = controller.receber(
                "assinatura-falsa", "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void assinaturaExpirada_retorna401() {
        when(recebimento.receber(
                "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY, "assinatura"))
                .thenReturn(ServicoRecebimento.Resultado.ASSINATURA_EXPIRADA);

        ResponseEntity<Void> resposta = controller.receber(
                "assinatura", "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void kafkaIndisponivel_retorna503() {
        when(recebimento.receber(
                "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY, "assinatura"))
                .thenReturn(ServicoRecebimento.Resultado.INDISPONIVEL);

        ResponseEntity<Void> resposta = controller.receber(
                "assinatura", "empresaX", "erp-exemplo", "VENDAS", TIMESTAMP, "v2", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void segredoDesconhecido_retorna401() {
        when(recebimento.receber("empresaX", "erp-exemplo", "VENDAS", null, "v1", BODY, "qualquer"))
                .thenReturn(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);

        ResponseEntity<Void> resposta = controller.receber(
                "qualquer", "empresaX", "erp-exemplo", "VENDAS", null, "v1", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
