package dev.bruno.webhookreceiver.api;

import java.time.OffsetDateTime;

/** Um evento completo, incluindo request/response originais e posicao no Kafka. */
public record EventoDetalhe(
        long id,
        String empresa,
        String erp,
        String evento,
        String hashBody,
        String request,
        String response,
        int status,
        int tentativas,
        OffsetDateTime agendadoPara,
        int kafkaParticao,
        long kafkaOffset,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
