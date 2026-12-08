package dev.bruno.webhookreceiver.api.usuarios;

import java.time.OffsetDateTime;
import java.util.List;

/** Usuario do console sem o hash da senha (o que a API devolve). */
public record UsuarioResumo(
        long id,
        String nome,
        boolean ativo,
        List<String> perfis,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm) {
}
