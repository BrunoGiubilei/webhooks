package dev.bruno.webhookreceiver.api;

import java.time.Instant;
import java.util.Map;

/**
 * Uma mensagem parada em webhooks-dlt. O id e "particao-offset" porque o Kafka
 * identifica mensagem por posicao; a DLT nao e apagada ao reprocessar.
 */
public record MensagemDlt(
        String id,
        int particao,
        long offset,
        String chave,
        String body,
        Map<String, String> headers,
        Instant timestamp) {
}
