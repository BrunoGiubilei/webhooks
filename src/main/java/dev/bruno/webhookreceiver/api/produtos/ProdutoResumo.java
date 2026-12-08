package dev.bruno.webhookreceiver.api.produtos;

import java.time.OffsetDateTime;

public record ProdutoResumo(
        long id,
        long empresaId,
        String empresa,
        String sku,
        String codbarras,
        String nome,
        String unidade,
        boolean ativo,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
