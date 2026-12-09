package dev.bruno.webhookreceiver.api.metricas;

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Proxy autenticado do scrape Prometheus para o console.
 *
 * <p>O /actuator/prometheus fica exposto so no perfil local; aqui o console passa
 * pelo /api (autenticado) e o actuator continua fechado em producao.
 */
@RestController
@RequestMapping("/api/metricas")
public class MetricasController {

    private final PrometheusMeterRegistry registro;

    public MetricasController(PrometheusMeterRegistry registro) {
        this.registro = registro;
    }

    @GetMapping(value = "/prometheus", produces = MediaType.TEXT_PLAIN_VALUE)
    public String prometheus() {
        return registro.scrape();
    }
}
