package dev.bruno.webhookreceiver.api.estoque;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Uma linha do ledger: o que mudou, de quanto para quanto e por qual webhook. */
public record MovimentacaoResumo(
        long id,
        long webhookId,
        String empresa,
        String sku,
        String produto,
        String deposito,
        String tipo,
        BigDecimal quantidade,
        BigDecimal saldoAnterior,
        BigDecimal saldoNovo,
        String motivo,
        String documento,
        OffsetDateTime ocorridoEm,
        OffsetDateTime criadoEm) {
}
