package dev.bruno.webhookreceiver.api.metricas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MetricasControllerTest {

    @Mock
    private PrometheusMeterRegistry registro;

    @Test
    void prometheusDevolveOScrapeDoRegistro() {
        when(registro.scrape())
                .thenReturn("webhook_eventos_total{resultado=\"sucesso\",} 2.0\n");

        var controller = new MetricasController(registro);

        assertThat(controller.prometheus()).contains("webhook_eventos_total").contains("2.0");
    }
}
