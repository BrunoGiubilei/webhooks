package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado = servico.receber(
                "empresaX", "erp-exemplo", "VENDAS", BODY, AssinaturaHmac.assinar(SEGREDO, BODY));

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ACEITO);
        var registro = capturarEnvio();
        assertThat(registro.topic()).isEqualTo("webhooks");
        assertThat(registro.key()).isEqualTo("empresaX_erp-exemplo_VENDAS");
        assertThat(registro.value()).isEqualTo(BODY);
        assertThat(header(registro, "empresa")).isEqualTo("empresaX");
        assertThat(header(registro, "erp")).isEqualTo("erp-exemplo");
        assertThat(header(registro, "evento")).isEqualTo("VENDAS");
    }

    @Test
    void assinaturaInvalida_naoPublica() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado =
                servico.receber("empresaX", "erp-exemplo", "VENDAS", BODY, "assinatura-falsa");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void bodyAdulteradoDepoisDeAssinado_naoPublica() throws Exception {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        String assinatura = AssinaturaHmac.assinar(SEGREDO, BODY);

        var resultado = servico.receber(
                "empresaX", "erp-exemplo", "VENDAS", "{\"produto\":\"Y\"}", assinatura);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void segredoDesconhecido_naoPublica() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.empty());

        var resultado = servico.receber("empresaX", "erp-exemplo", "VENDAS", BODY, "qualquer");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);
        verifyNoInteractions(kafka);
    }

    @Test
    void envioPelaApi_assinaComOSegredoDaIntegracaoSemExigirAssinaturaExterna() {
        when(segredos.buscar("empresa-exemplo", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado = servico.enviar("empresa-exemplo", "erp-exemplo", "ESTOQUE", BODY);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ACEITO);
        var registro = capturarEnvio();
        assertThat(registro.key()).isEqualTo("empresa-exemplo_erp-exemplo_ESTOQUE");
        assertThat(header(registro, "empresa")).isEqualTo("empresa-exemplo");
        assertThat(header(registro, "erp")).isEqualTo("erp-exemplo");
        assertThat(header(registro, "evento")).isEqualTo("ESTOQUE");
    }

    @Test
    void envioPelaApi_semIntegracaoEmModoEstrito_naoPublica() {
        when(segredos.buscar("empresaB", "erp-exemplo")).thenReturn(Optional.empty());

        var resultado = servico.enviar("empresaB", "erp-exemplo", "VENDAS", BODY);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);
        verifyNoInteractions(kafka);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private ProducerRecord<String, String> capturarEnvio() {
        ArgumentCaptor<ProducerRecord<String, String>> captor =
                ArgumentCaptor.forClass((Class) ProducerRecord.class);
        verify(kafka).send(captor.capture());
        return captor.getValue();
    }

    private static String header(ProducerRecord<String, String> registro, String nome) {
        var header = registro.headers().lastHeader(nome);
        assertThat(header).as("header %s", nome).isNotNull();
        return new String(header.value(), UTF_8);
    }
}
