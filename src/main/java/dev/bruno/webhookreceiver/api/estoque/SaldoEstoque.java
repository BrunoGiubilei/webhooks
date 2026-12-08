package dev.bruno.webhookreceiver.api.estoque;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Saldo materializado de um produto num depósito (o ledger explica como chegou). */
public record SaldoEstoque(
        long produtoId,
        String empresa,
        String sku,
        String produto,
        long depositoId,
        String deposito,
        BigDecimal quantidade,
        OffsetDateTime atualizadoEm) {
}
