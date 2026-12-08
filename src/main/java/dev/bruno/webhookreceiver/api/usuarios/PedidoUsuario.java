package dev.bruno.webhookreceiver.api.usuarios;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Cadastro de usuario do console. A senha chega em texto e vira BCrypt no servidor. */
public record PedidoUsuario(
        @NotBlank String nome,
        @NotBlank @Size(min = 8, message = "senha precisa de ao menos 8 caracteres") String senha,
        @NotEmpty List<String> perfis,
        Boolean ativo) {

    public PedidoUsuario {
        if (ativo == null) {
            ativo = true;
        }
    }
}
