package dev.bruno.webhookreceiver.api;

import java.time.OffsetDateTime;

/** Cliente do console. O segredo nunca sai inteiro: so a versao mascarada. */
public record ClienteResumo(
        long id,
        String empresa,
        String erp,
        boolean ativo,
        String segredoMascarado,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
