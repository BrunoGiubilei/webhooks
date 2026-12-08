package dev.bruno.webhookreceiver.api.clientes;

import java.time.OffsetDateTime;

/** Cliente final de uma empresa, com o documento normalizado (so digitos). */
public record ClienteFinalResumo(
        long id,
        long empresaId,
        String empresa,
        String documento,
        String nome,
        String status,
        String clienteExternoId,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
