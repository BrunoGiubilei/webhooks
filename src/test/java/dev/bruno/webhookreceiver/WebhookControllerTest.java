package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;

@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {

    private static final String SEGREDO = "segredo-de-teste";

    @Mock
    private KafkaTemplate<String, String> kafka;

    private WebhookController controller;

    @BeforeEach
    void preparar() {
        controller = new WebhookController(kafka,
                new WebhookProperties(SEGREDO, new WebhookProperties.Retry(1000, 2)));
    }

    @Test
    void assinaturaValida_publicaNoKafkaComChaveComposta_eRetorna202() throws Exception {
        String body = "{\"produto\":\"X\"}";
        String assinatura = WebhookController.hmacSha256(SEGREDO, body);

        ResponseEntity<Void> resposta =
                controller.receber(assinatura, "empresaX", "PROTHEUS", "VENDAS", body);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(kafka).send("webhooks", "empresaX_PROTHEUS_VENDAS", body);
    }

    @Test
    void assinaturaInvalida_retorna401_eNaoPublica() throws Exception {
        ResponseEntity<Void> resposta = controller.receber(
                "assinatura-falsa", "empresaX", "PROTHEUS", "VENDAS", "{\"produto\":\"X\"}");

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(kafka);
    }

    @Test
    void bodyAlteradoDepoisDeAssinado_retorna401_eNaoPublica() throws Exception {
        String original = "{\"valor\":10}";
        String assinatura = WebhookController.hmacSha256(SEGREDO, original);
        String adulterado = "{\"valor\":9999}";

        ResponseEntity<Void> resposta =
                controller.receber(assinatura, "empresaX", "PROTHEUS", "VENDAS", adulterado);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(kafka);
    }
}
