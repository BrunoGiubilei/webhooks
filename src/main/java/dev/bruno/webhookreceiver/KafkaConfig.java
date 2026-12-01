package dev.bruno.webhookreceiver;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
class KafkaConfig {

    @Bean
    NewTopic webhooksTopic() {
        return TopicBuilder.name("webhooks").partitions(3).replicas(1).build();
    }
}
