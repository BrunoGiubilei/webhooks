package dev.bruno.webhookreceiver;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Métricas de negócio (o que Datadog/Prometheus não sabem sozinhos).
 *
 * <p>Regra de ouro: registrar só DEPOIS do commit. Counter incrementado antes
 * de uma transação que dá rollback conta um evento que não existe.
 */
@Component
class MetricasWebhook {

    static final String NOME = "webhook.eventos";

    private final MeterRegistry registry;

    MetricasWebhook(MeterRegistry registry) {
        this.registry = registry;
    }

    void registrar(ResultadoWebhook resultado) {
        Counter.builder(NOME)
                .description("Eventos de webhook por resultado do processamento")
                .tag("resultado", resultado.tag())
                .register(registry)
                .increment();
    }
}
