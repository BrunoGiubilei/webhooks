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
import org.springframework.kafka.core.KafkaTemplate;

@ExtendWith(MockitoExtension.class)
class ServicoRecebimentoTest {

    private static final String SEGREDO = "segredo-de-teste";
    private static final String BODY = "{\"produto\":\"X\"}";

    @Mock
    private KafkaTemplate<String, String> kafka;

    @Mock
    private SegredoService segredos;

    private ServicoRecebimento servico;

    @BeforeEach
    void preparar() {
        servico = new ServicoRecebimento(kafka, segredos);
    }

    @Test
    void assinaturaValida_publicaComChaveComposta() throws Exception {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.of(SEGREDO));

        var resultado = servico.receber(
                "empresaX", "PROTHEUS", "VENDAS", BODY, AssinaturaHmac.assinar(SEGREDO, BODY));

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ACEITO);
        verify(kafka).send("webhooks", "empresaX_PROTHEUS_VENDAS", BODY);
    }

    @Test
    void assinaturaInvalida_naoPublica() {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.of(SEGREDO));

        var resultado =
                servico.receber("empresaX", "PROTHEUS", "VENDAS", BODY, "assinatura-falsa");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void bodyAdulteradoDepoisDeAssinado_naoPublica() throws Exception {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.of(SEGREDO));
        String assinatura = AssinaturaHmac.assinar(SEGREDO, BODY);

        var resultado = servico.receber(
                "empresaX", "PROTHEUS", "VENDAS", "{\"produto\":\"Y\"}", assinatura);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void segredoDesconhecido_naoPublica() {
        when(segredos.buscar("empresaX", "PROTHEUS")).thenReturn(Optional.empty());

        var resultado = servico.receber("empresaX", "PROTHEUS", "VENDAS", BODY, "qualquer");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);
        verifyNoInteractions(kafka);
    }

    @Test
    void envioPelaApi_assinaComOSegredoDoClienteSemExigirAssinaturaExterna() {
        when(segredos.buscar("QueijosFrescoLTDA", "QFERP")).thenReturn(Optional.of(SEGREDO));

        var resultado = servico.enviar("QueijosFrescoLTDA", "QFERP", "ESTOQUE", BODY);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ACEITO);
        verify(kafka).send("webhooks", "QueijosFrescoLTDA_QFERP_ESTOQUE", BODY);
    }

    @Test
    void envioPelaApi_semClienteEmModoEstrito_naoPublica() {
        when(segredos.buscar("empresaB", "BLING")).thenReturn(Optional.empty());

        var resultado = servico.enviar("empresaB", "BLING", "VENDAS", BODY);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);
        verifyNoInteractions(kafka);
    }
}
