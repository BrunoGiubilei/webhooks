package dev.bruno.webhookreceiver;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class WebhookListener {

    private final ProcessadorWebhook processador;
    private final MetricasWebhook metricas;

    WebhookListener(ProcessadorWebhook processador, MetricasWebhook metricas) {
        this.processador = processador;
        this.metricas = metricas;
    }

    @KafkaListener(topics = "webhooks")
    void receber(ConsumerRecord<String, String> registro) {
        var identificacao = IdentificacaoEvento.de(registro.headers(), registro.key());
        System.out.printf("chave=%s empresa=%s erp=%s evento=%s partição=%d offset=%d%n",
                registro.key(), identificacao.empresa(), identificacao.erp(),
                identificacao.evento(), registro.partition(), registro.offset());
        // processar() só retorna depois do commit da transação: a métrica
        // registrada aqui nunca conta um evento que deu rollback.
        ResultadoWebhook resultado = processador.processar(
                identificacao.empresa(), identificacao.erp(), identificacao.evento(),
                registro.partition(), registro.offset(), registro.value());
        metricas.registrar(resultado);
    }
}
