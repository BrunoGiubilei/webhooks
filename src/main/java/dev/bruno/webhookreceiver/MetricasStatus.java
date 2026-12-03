package dev.bruno.webhookreceiver;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Estado atual do banco como gauge: quantas linhas por status existem agora.
 *
 * <p>Serve para comparar com os counters de negocio: o counter so cresce e
 * comeca do zero quando a aplicacao reinicia; o gauge mostra o estado real da
 * tabela. Quando os dois divergem, alguem esta errado.
 */
@Component
class MetricasStatus {

    private static final Logger log = LoggerFactory.getLogger(MetricasStatus.class);
    private static final int[] STATUS = {1, 2, 3, 4, 5};

    private final JdbcTemplate jdbc;
    private final Map<Integer, AtomicLong> valores = new ConcurrentHashMap<>();

    MetricasStatus(JdbcTemplate jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        for (int status : STATUS) {
            AtomicLong valor = new AtomicLong();
            valores.put(status, valor);
            Gauge.builder("webhook.status", valor, AtomicLong::get)
                    .description("Linhas da tabela webhook por status (estado atual)")
                    .tag("status", String.valueOf(status))
                    .register(registry);
        }
    }

    @Scheduled(fixedRateString = "${webhook.metricas.intervalo-ms:5000}")
    void coletar() {
        try {
            jdbc.query("SELECT status, count(*) AS total FROM webhook GROUP BY status",
                    rs -> {
                        AtomicLong valor = valores.get(rs.getInt("status"));
                        if (valor != null) {
                            valor.set(rs.getLong("total"));
                        }
                    });
        } catch (Exception e) {
            log.debug("nao consegui contar os status: {}", e.toString());
        }
    }
}
