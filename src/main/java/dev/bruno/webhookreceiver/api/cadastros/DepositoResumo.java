package dev.bruno.webhookreceiver.api.cadastros;

import java.time.OffsetDateTime;

public record DepositoResumo(
        long id,
        long empresaId,
        String empresa,
        String codigo,
        String nome,
        boolean ativo,
        OffsetDateTime criadoEm) {
}
