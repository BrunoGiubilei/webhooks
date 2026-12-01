package dev.bruno.webhookreceiver;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class WebhookListener {

    private final ProcessadorWebhook processador;

    WebhookListener(ProcessadorWebhook processador) {
        this.processador = processador;
    }

    @KafkaListener(topics = "webhooks")
    void receber(ConsumerRecord<String, String> registro) {
        System.out.printf("chave=%s partição=%d offset=%d%n",
                registro.key(), registro.partition(), registro.offset());
        processador.processar(registro.key(), registro.partition(),
                registro.offset(), registro.value());
    }
}
