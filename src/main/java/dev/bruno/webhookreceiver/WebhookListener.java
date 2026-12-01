package dev.bruno.webhookreceiver;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class WebhookListener {

    @KafkaListener(topics = "webhooks")
    void processar(ConsumerRecord<String, String> registro) throws InterruptedException {
        System.out.printf("chave=%s partição=%d offset=%d%n",
                registro.key(), registro.partition(), registro.offset());
        System.out.println(registro.value());
        // Thread.sleep(20_000); // temporário simula lentidão
    }
}
