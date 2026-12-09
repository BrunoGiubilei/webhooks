package dev.bruno.webhookreceiver;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class KafkaConfig {

    @Bean
    NewTopic webhooksTopic() {
        return TopicBuilder.name("webhooks").partitions(3).replicas(1).build();
    }

    // Spring Kafka 4.x usa o sufixo "-dlt" por padrão (era ".DLT" até a 3.x).
    @Bean
    NewTopic webhooksDltTopic() {
        return TopicBuilder.name("webhooks-dlt").partitions(3).replicas(1).build();
    }

    /**
     * Retry bloqueante: a partição espera, preservando a ordem por chave (mesma
     * garantia do fifo_empresa_erp_evento do sistema legado). Esgotadas as tentativas,
     * o DeadLetterPublishingRecoverer publica em webhooks-dlt com a mesma chave
     * e adiciona headers com origem (tópico/partição/offset) e a exceção.
     */
    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafka,
                                     RegistradorFalha registrador,
                                     MetricasWebhook metricas,
                                     WebhookProperties props) {
        var publicadorDlt = new DeadLetterPublishingRecoverer(kafka);
        long intervalo = props.retry().intervaloMs();
        long tentativas = props.retry().maxTentativas();

        // Ordem: primeiro garante a mensagem na DLT, depois registra o status 4
        // (commit próprio). Se o banco falhar, a DLT já tem o evento e a
        // recuperação é refeita — prefiro duplicar na DLT a perder o evento.
        ConsumerRecordRecoverer registraEApublica = (registro, ex) -> {
            publicadorDlt.accept(registro, ex);
            // Nao-retentavel falhou so 1 vez; o resto gastou retry + a inicial.
            boolean naoRetentavel = naoRetentavel(ex)
                    || naoRetentavel(ex.getCause());
            int execucoes = naoRetentavel ? 1 : (int) tentativas + 1;
            registrador.registrar(registro, execucoes, ex);
            // registrar() é REQUIRES_NEW: ao retornar, a transação já comitou.
            metricas.registrar(ResultadoWebhook.FALHA);
        };

        var handler = new DefaultErrorHandler(registraEApublica, new FixedBackOff(intervalo, tentativas));
        // Default é false: sem isto o offset não é confirmado e o evento voltaria para sempre.
        handler.setCommitRecovered(true);
        // Payload invalido / cliente desconhecido nao melhoram com retry: DLT direto.
        handler.addNotRetryableExceptions(
                PayloadInvalidoException.class, ClienteDesconhecidoException.class);
        handler.setRetryListeners((registro, ex, n) -> {
            Throwable causa = ex.getCause() != null ? ex.getCause() : ex;
            System.out.printf("tentativa %d falhou: chave=%s partição=%d offset=%d erro=%s%n",
                    n, registro.key(), registro.partition(), registro.offset(), causa.getMessage());
        });
        return handler;
    }

    private static boolean naoRetentavel(Throwable erro) {
        return erro instanceof PayloadInvalidoException
                || erro instanceof ClienteDesconhecidoException;
    }
}
