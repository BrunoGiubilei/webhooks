package dev.bruno.webhookreceiver.api.cadastros;

import java.time.OffsetDateTime;

public record ErpResumo(
        long id,
        String codigo,
        String nome,
        boolean ativo,
        OffsetDateTime criadoEm) {
}
