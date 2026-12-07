package dev.bruno.webhookreceiver.api;

import java.time.OffsetDateTime;

/** Linha da tabela webhook na listagem (sem request/response completos). */
public record EventoResumo(
        long id,
        String empresa,
        String erp,
        String evento,
        int status,
        int tentativas,
        int kafkaParticao,
        long kafkaOffset,
        OffsetDateTime criadoEm) {
}
