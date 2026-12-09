package dev.bruno.webhookreceiver.api;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Leitura e reprocessamento da DLT. O console usa um consumidor proprio com
 * assign() (sem entrar no grupo do processador) e le por posicao, sem commitar.
 * Reprocessar republica no topico principal; a mensagem original continua na
 * DLT, porque Kafka nao apaga mensagem.
 */
@Service
public class DltServico {

    private static final Logger log = LoggerFactory.getLogger(DltServico.class);

    public static final String TOPICO_DLT = "webhooks-dlt";
    public static final String TOPICO_ORIGEM = "webhooks";

    private static final Duration ESPERA = Duration.ofMillis(300);

    private final KafkaTemplate<String, String> kafka;
    private final String bootstrapServers;

    public DltServico(
            KafkaTemplate<String, String> kafka,
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        this.kafka = kafka;
        this.bootstrapServers = bootstrapServers;
    }

    public List<MensagemDlt> listar(int limite) {
        if (limite < 1 || limite > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limite deve estar entre 1 e 500");
        }
        try (var consumidor = consumidor()) {
            var particoes = particoesDoTopico(consumidor);
            if (particoes.isEmpty()) {
                return List.of();
            }
            consumidor.assign(particoes);
            var fins = consumidor.endOffsets(particoes);
            var inicios = consumidor.beginningOffsets(particoes);

            long disponiveis = 0;
            for (var particao : particoes) {
                long fim = fins.getOrDefault(particao, 0L);
                long inicio = Math.max(inicios.getOrDefault(particao, 0L), fim - limite);
                disponiveis += fim - inicio;
                consumidor.seek(particao, inicio);
            }
            if (disponiveis == 0) {
                return List.of();
            }

            var registros = new ArrayList<ConsumerRecord<String, String>>();
            long maximo = limite * particoes.size();
            long prazo = System.currentTimeMillis() + 1500;
            while (registros.size() < maximo && System.currentTimeMillis() < prazo) {
                consumidor.poll(ESPERA).forEach(registros::add);
            }
            return registros.stream()
                    .sorted(Comparator.comparingLong(
                            (ConsumerRecord<String, String> registro) -> registro.timestamp()).reversed())
                    .limit(limite)
                    .map(this::paraMensagem)
                    .toList();
        }
    }

    public ResultadoReprocessamento reprocessar(String id) {
        CoordenadaDlt coordenada;
        try {
            coordenada = CoordenadaDlt.parse(id);
        } catch (IllegalArgumentException erro) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, erro.getMessage());
        }

        try (var consumidor = consumidor()) {
            var particao = new TopicPartition(TOPICO_DLT, coordenada.particao());
            consumidor.assign(List.of(particao));
            consumidor.seek(particao, coordenada.offset());

            ConsumerRecord<String, String> encontrado = null;
            long prazo = System.currentTimeMillis() + 3000;
            while (encontrado == null && System.currentTimeMillis() < prazo) {
                for (var registro : consumidor.poll(ESPERA)) {
                    if (registro.partition() == coordenada.particao()
                            && registro.offset() == coordenada.offset()) {
                        encontrado = registro;
                        break;
                    }
                }
            }
            if (encontrado == null) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "mensagem " + id + " nao encontrada na DLT");
            }

            try {
                // Republica com os headers originais (menos os kafka_dlt-* que o
                // recoverer acrescentou): sem eles o consumidor perderia empresa/
                // erp/evento e cairia no split ambíguo da chave.
                var headers = new RecordHeaders();
                encontrado.headers().forEach(header -> {
                    if (!header.key().startsWith("kafka_dlt-")) {
                        headers.add(header.key(), header.value());
                    }
                });
                var resultado = kafka
                        .send(new ProducerRecord<>(TOPICO_ORIGEM, null, encontrado.key(),
                                encontrado.value(), headers))
                        .get(5, TimeUnit.SECONDS);
                var meta = resultado.getRecordMetadata();
                return new ResultadoReprocessamento(id, TOPICO_ORIGEM, meta.partition(), meta.offset());
            } catch (InterruptedException erro) {
                Thread.currentThread().interrupt();
                throw new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "interrompido ao publicar na origem");
            } catch (ExecutionException | TimeoutException erro) {
                log.warn("falha ao publicar na origem o evento {}", id, erro);
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "falha ao publicar no Kafka (broker indisponivel ou timeout); tente de novo");
            }
        }
    }

    private KafkaConsumer<String, String> consumidor() {
        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        // assign() nao entra em grupo, mas o cliente ainda pede um group.id.
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "console-dlt-" + UUID.randomUUID());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new KafkaConsumer<>(props);
    }

    private static List<TopicPartition> particoesDoTopico(KafkaConsumer<String, String> consumidor) {
        var infos = consumidor.partitionsFor(TOPICO_DLT);
        if (infos == null) {
            return List.of();
        }
        return infos.stream()
                .map(info -> new TopicPartition(info.topic(), info.partition()))
                .toList();
    }

    private MensagemDlt paraMensagem(ConsumerRecord<String, String> registro) {
        var headers = new LinkedHashMap<String, String>();
        registro.headers().forEach(header -> {
            if (header.value() != null) {
                headers.put(header.key(), new String(header.value(), UTF_8));
            }
        });
        return new MensagemDlt(
                new CoordenadaDlt(registro.partition(), registro.offset()).toString(),
                registro.partition(),
                registro.offset(),
                registro.key(),
                registro.value(),
                headers,
                Instant.ofEpochMilli(registro.timestamp()));
    }
}
