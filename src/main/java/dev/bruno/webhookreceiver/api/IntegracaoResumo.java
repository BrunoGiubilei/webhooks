package dev.bruno.webhookreceiver.api;

import java.time.OffsetDateTime;

/** Integracao do console. O segredo nunca sai inteiro: so a versao mascarada. */
public record IntegracaoResumo(
        long id,
        String empresa,
        String erp,
        boolean ativo,
        String segredoMascarado,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
