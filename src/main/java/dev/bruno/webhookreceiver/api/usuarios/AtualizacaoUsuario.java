package dev.bruno.webhookreceiver.api.usuarios;

import jakarta.validation.constraints.Size;
import java.util.List;

/** Alteracao parcial: campos nulos ficam como estao (senha nula = nao troca). */
public record AtualizacaoUsuario(
        @Size(min = 8, message = "senha precisa de ao menos 8 caracteres") String senha,
        Boolean ativo,
        List<String> perfis) {
}
