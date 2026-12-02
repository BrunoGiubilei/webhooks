package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

/**
 * Testa a métrica de negócio sem Datadog nem Prometheus: o {@link SimpleMeterRegistry}
 * é um registro em memória que permite ler o valor do contador.
 */
class MetricasWebhookTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MetricasWebhook metricas = new MetricasWebhook(registry);

    @Test
    void cadaResultadoTemSuaSerie() {
        metricas.registrar(ResultadoWebhook.SUCESSO);
        metricas.registrar(ResultadoWebhook.SUCESSO);
        metricas.registrar(ResultadoWebhook.FALHA);

        assertThat(valor("sucesso")).isEqualTo(2.0);
        assertThat(valor("falha")).isEqualTo(1.0);
        assertThat(valor("duplicado")).isZero();
    }

    @Test
    void nomeDaSerieSegueOFormatoDeMetrica() {
        metricas.registrar(ResultadoWebhook.REENTREGA);

        assertThat(registry.find("webhook.eventos").tag("resultado", "reentrega").counter())
                .isNotNull();
    }

    private double valor(String resultado) {
        Counter contador = registry.find(MetricasWebhook.NOME)
                .tag("resultado", resultado)
                .counter();
        return contador == null ? 0.0 : contador.count();
    }
}
