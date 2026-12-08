package dev.bruno.webhookreceiver.api.cadastros;

import java.time.OffsetDateTime;

public record EmpresaResumo(
        long id,
        String nome,
        String cnpj,
        boolean permitirEstoqueNegativo,
        boolean ativo,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
