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

    @Mock
    private ServicoRecebimento recebimento;

    private WebhookController controller;

    @BeforeEach
    void preparar() {
        controller = new WebhookController(recebimento);
    }

    @Test
    void eventoAceito_retorna202() {
        when(recebimento.receber("empresaX", "PROTHEUS", "VENDAS", BODY, "assinatura"))
                .thenReturn(ServicoRecebimento.Resultado.ACEITO);

        ResponseEntity<Void> resposta =
                controller.receber("assinatura", "empresaX", "PROTHEUS", "VENDAS", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void assinaturaInvalida_retorna401() {
        when(recebimento.receber("empresaX", "PROTHEUS", "VENDAS", BODY, "assinatura-falsa"))
                .thenReturn(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);

        ResponseEntity<Void> resposta =
                controller.receber("assinatura-falsa", "empresaX", "PROTHEUS", "VENDAS", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void segredoDesconhecido_retorna401() {
        when(recebimento.receber("empresaX", "PROTHEUS", "VENDAS", BODY, "qualquer"))
                .thenReturn(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);

        ResponseEntity<Void> resposta =
                controller.receber("qualquer", "empresaX", "PROTHEUS", "VENDAS", BODY);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
