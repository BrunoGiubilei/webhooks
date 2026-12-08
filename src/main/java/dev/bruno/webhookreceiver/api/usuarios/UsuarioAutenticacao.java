package dev.bruno.webhookreceiver.api.usuarios;

import java.util.List;

/** Dados que o login precisa: hash BCrypt e perfis para virar authorities. */
public record UsuarioAutenticacao(
        String nome,
        String senhaHash,
        boolean ativo,
        List<String> perfis) {
}
