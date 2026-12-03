package dev.bruno.webhookreceiver;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.ListConsumerGroupOffsetsSpec;
import org.apache.kafka.clients.admin.ListOffsetsResult.ListOffsetsResultInfo;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.TopicPartitionInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Lag do consumidor calculado no BROKER (log-end-offset - offset commitado).
 *
 * <p>Por que não usar só o gauge do cliente Kafka: {@code records-lag-max} é
 * calculado durante o fetch. Quando o consumidor está travado no backoff do
 * retry ele não faz poll, não faz fetch, e o gauge fica congelado no último
 * valor — justamente no momento em que o lag importa. Aqui o número vem do
 * broker e continua subindo enquanto o consumidor está parado. É o que a
 * integração de Kafka do Datadog faz.
 *
 * <p>API do Kafka 4.x: {@code endOffsets} não existe mais; o equivalente é
 * {@code listOffsets} com {@link OffsetSpec#latest()}.
 */
@Component
class MetricasKafka {

    private static final Logger log = LoggerFactory.getLogger(MetricasKafka.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final String servidores;
    private final String grupo;
    private final String topico;
    private final MeterRegistry registry;
    private final Map<Integer, AtomicLong> lagPorParticao = new ConcurrentHashMap<>();
    private final AtomicLong lagTotal = new AtomicLong();

    private AdminClient admin;

    MetricasKafka(@Value("${spring.kafka.bootstrap-servers}") String servidores,
                  @Value("${spring.kafka.consumer.group-id}") String grupo,
                  @Value("${webhook.topico:webhooks}") String topico,
                  MeterRegistry registry) {
        this.servidores = servidores;
        this.grupo = grupo;
        this.topico = topico;
        this.registry = registry;
        // Nome SEM ".total": no OpenMetrics o sufixo _total e reservado a counters.
        // Um gauge chamado "webhook.lag.broker.total" e exportado como
        // "webhook_lag_broker" (o sufixo e removido) e colide com o gauge por
        // particao, que some do /actuator/prometheus.
        Gauge.builder("webhook.lag.broker.mensagens", lagTotal, AtomicLong::get)
                .description("Soma do lag de todas as particoes, medido no broker")
                .register(registry);
    }

    private synchronized AdminClient admin() {
        if (admin == null) {
            admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, servidores));
        }
        return admin;
    }

    @Scheduled(fixedRateString = "${webhook.metricas.intervalo-ms:5000}")
    void coletar() {
        try {
            List<TopicPartitionInfo> particoes = admin().describeTopics(List.of(topico))
                    .allTopicNames().get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                    .get(topico).partitions();
            List<TopicPartition> topicPartitions = particoes.stream()
                    .map(info -> new TopicPartition(topico, info.partition()))
                    .toList();

            Map<TopicPartition, OffsetSpec> pedidoFim = topicPartitions.stream()
                    .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));
            Map<TopicPartition, ListOffsetsResultInfo> fim = admin().listOffsets(pedidoFim)
                    .all().get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

            Map<TopicPartition, OffsetAndMetadata> commitados = admin()
                    .listConsumerGroupOffsets(Map.of(grupo,
                            new ListConsumerGroupOffsetsSpec()
                                    .topicPartitions(new HashSet<>(topicPartitions))))
                    .partitionsToOffsetAndMetadata()
                    .get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

            long total = 0;
            for (TopicPartition tp : topicPartitions) {
                long fimOffset = fim.containsKey(tp) ? fim.get(tp).offset() : 0L;
                long commitado = commitados.containsKey(tp) ? commitados.get(tp).offset() : 0L;
                long lag = Math.max(0, fimOffset - commitado);
                total += lag;

                AtomicLong valor = lagPorParticao.computeIfAbsent(tp.partition(), particao -> {
                    AtomicLong novo = new AtomicLong();
                    Gauge.builder("webhook.lag.broker", novo, AtomicLong::get)
                            .description("Lag da particao medido no broker")
                            .tag("partition", String.valueOf(particao))
                            .register(registry);
                    return novo;
                });
                valor.set(lag);
            }
            lagTotal.set(total);
        } catch (Exception e) {
            // Kafka fora do ar nao pode derrubar a aplicacao; o gauge fica com o ultimo valor.
            log.debug("nao consegui calcular o lag do broker: {}", e.toString());
        }
    }

    @PreDestroy
    void fechar() {
        if (admin != null) {
            admin.close();
        }
    }
}
