package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@ExtendWith(MockitoExtension.class)
class ServicoRecebimentoTest {

    private static final String SEGREDO = "segredo-de-teste";
    private static final String BODY = "{\"produto\":\"X\"}";
    private static final long JANELA_SEGUNDOS = 300;
    private static final long TIMEOUT_MS = 5000;

    @Mock
    private KafkaTemplate<String, String> kafka;

    @Mock
    private SegredoService segredos;

    private ServicoRecebimento servico;

    @BeforeEach
    void preparar() {
        servico = new ServicoRecebimento(kafka, segredos, props(true));
    }

    private static WebhookProperties props(boolean aceitarV1) {
        return props(aceitarV1, TIMEOUT_MS);
    }

    private static WebhookProperties props(boolean aceitarV1, long timeoutMs) {
        return new WebhookProperties("segredo", new WebhookProperties.Retry(0, 0),
                new WebhookProperties.Assinatura(aceitarV1, JANELA_SEGUNDOS),
                new WebhookProperties.Publicacao(timeoutMs), false,
                new WebhookProperties.Vendas(false));
    }

    /** Mock do Kafka confirmando a entrega (o future do send completa). */
    @SuppressWarnings("unchecked")
    private void kafkaAceita() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    private static long agora() {
        return Instant.now().getEpochSecond();
    }

    @Test
    void assinaturaV2Valida_publicaComChaveComposta() throws Exception {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        kafkaAceita();
        long ts = agora();

        var resultado = servico.receber("empresaX", "erp-exemplo", "VENDAS", ts, "v2", BODY,
                AssinaturaHmac.assinar(SEGREDO, "empresaX", "erp-exemplo", "VENDAS", ts, BODY));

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
    void eventoTrocadoDepoisDeAssinado_naoPublica() throws Exception {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        long ts = agora();
        String assinatura =
                AssinaturaHmac.assinar(SEGREDO, "empresaX", "erp-exemplo", "VENDAS", ts, BODY);

        // Mesmo body e mesma assinatura, só o header X-Evento mudou.
        var resultado =
                servico.receber("empresaX", "erp-exemplo", "ESTOQUE", ts, "v2", BODY, assinatura);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void empresaTrocadaDepoisDeAssinada_naoPublica() throws Exception {
        // Mesmo segredo no par informado (modo global): só a assinatura dos identificadores impede.
        when(segredos.buscar("empresaY", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        long ts = agora();
        String assinatura =
                AssinaturaHmac.assinar(SEGREDO, "empresaX", "erp-exemplo", "VENDAS", ts, BODY);

        var resultado =
                servico.receber("empresaY", "erp-exemplo", "VENDAS", ts, "v2", BODY, assinatura);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void timestampForaDaJanela_naoPublica() throws Exception {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        long velho = agora() - JANELA_SEGUNDOS - 60;

        var resultado = servico.receber("empresaX", "erp-exemplo", "VENDAS", velho, "v2", BODY,
                AssinaturaHmac.assinar(SEGREDO, "empresaX", "erp-exemplo", "VENDAS", velho, BODY));

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_EXPIRADA);
        verifyNoInteractions(kafka);
    }

    @Test
    void v2SemTimestamp_naoPublica() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado =
                servico.receber("empresaX", "erp-exemplo", "VENDAS", null, "v2", BODY, "qualquer");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_EXPIRADA);
        verifyNoInteractions(kafka);
    }

    @Test
    void v1AceitaQuandoConfigurado() throws Exception {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        kafkaAceita();

        var resultado = servico.receber("empresaX", "erp-exemplo", "VENDAS", null, "v1", BODY,
                AssinaturaHmac.assinar(SEGREDO, BODY));

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ACEITO);
        assertThat(capturarEnvio().key()).isEqualTo("empresaX_erp-exemplo_VENDAS");
    }

    @Test
    void v1RecusadaQuandoDesligada() throws Exception {
        servico = new ServicoRecebimento(kafka, segredos, props(false));
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado = servico.receber("empresaX", "erp-exemplo", "VENDAS", null, "v1", BODY,
                AssinaturaHmac.assinar(SEGREDO, BODY));

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void versaoDesconhecida_naoPublica() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado =
                servico.receber("empresaX", "erp-exemplo", "VENDAS", null, "v9", BODY, "qualquer");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void assinaturaInvalida_naoPublica() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));

        var resultado = servico.receber(
                "empresaX", "erp-exemplo", "VENDAS", null, "v1", BODY, "assinatura-falsa");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void bodyAdulteradoDepoisDeAssinado_naoPublica() throws Exception {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        String assinatura = AssinaturaHmac.assinar(SEGREDO, BODY);

        var resultado = servico.receber(
                "empresaX", "erp-exemplo", "VENDAS", null, "v1", "{\"produto\":\"Y\"}", assinatura);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.ASSINATURA_INVALIDA);
        verifyNoInteractions(kafka);
    }

    @Test
    void segredoDesconhecido_naoPublica() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.empty());

        var resultado =
                servico.receber("empresaX", "erp-exemplo", "VENDAS", null, "v1", BODY, "qualquer");

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);
        verifyNoInteractions(kafka);
    }

    @Test
    void envioPelaApi_assinaComOSegredoDaIntegracaoSemExigirAssinaturaExterna() {
        when(segredos.buscar("empresa-exemplo", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        kafkaAceita();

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

    @Test
    void kafkaFalhaNaEntrega_naoAceita() {
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        CompletableFuture<SendResult<String, String>> falha = new CompletableFuture<>();
        falha.completeExceptionally(new IllegalStateException("broker fora"));
        when(kafka.send(any(ProducerRecord.class))).thenReturn(falha);

        var resultado = servico.enviar("empresaX", "erp-exemplo", "VENDAS", BODY);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.INDISPONIVEL);
    }

    @Test
    void kafkaSemConfirmacao_estouraTimeout() {
        servico = new ServicoRecebimento(kafka, segredos, props(true, 100));
        when(segredos.buscar("empresaX", "erp-exemplo")).thenReturn(Optional.of(SEGREDO));
        when(kafka.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        var resultado = servico.enviar("empresaX", "erp-exemplo", "VENDAS", BODY);

        assertThat(resultado).isEqualTo(ServicoRecebimento.Resultado.INDISPONIVEL);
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
