package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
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

    @Mock
    private SegredoService segredos;

    private WebhookController controller;

    @BeforeEach
    void preparar() {
        controller = new WebhookController(kafka, segredos);
    }

    @Test
    void assinaturaValida_publicaNoKafkaComChaveComposta_eRetorna202() throws Exception {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.of(SEGREDO));
        String body = "{\"produto\":\"X\"}";
        String assinatura = AssinaturaHmac.assinar(SEGREDO, body);

        ResponseEntity<Void> resposta =
                controller.receber(assinatura, "empresaX", "PROTHEUS", "VENDAS", body);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(kafka).send("webhooks", "empresaX_PROTHEUS_VENDAS", body);
    }

    @Test
    void assinaturaInvalida_retorna401_eNaoPublica() throws Exception {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.of(SEGREDO));

        ResponseEntity<Void> resposta = controller.receber(
                "assinatura-falsa", "empresaX", "PROTHEUS", "VENDAS", "{\"produto\":\"X\"}");

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(kafka);
    }

    @Test
    void bodyAlteradoDepoisDeAssinado_retorna401_eNaoPublica() throws Exception {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.of(SEGREDO));
        String original = "{\"valor\":10}";
        String assinatura = AssinaturaHmac.assinar(SEGREDO, original);
        String adulterado = "{\"valor\":9999}";

        ResponseEntity<Void> resposta =
                controller.receber(assinatura, "empresaX", "PROTHEUS", "VENDAS", adulterado);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(kafka);
    }

    @Test
    void clienteDesconhecidoEmModoEstrito_retorna401_eNaoPublica() throws Exception {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.empty());

        ResponseEntity<Void> resposta = controller.receber(
                "qualquer", "empresaX", "PROTHEUS", "VENDAS", "{\"produto\":\"X\"}");

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(kafka);
    }
}
