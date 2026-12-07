package dev.bruno.webhookreceiver.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Cadastro de cliente. ativo omitido vira true. */
public record PedidoCliente(
        @NotBlank String empresa,
        @NotBlank String erp,
        @NotBlank @Size(min = 8, message = "segredo precisa de ao menos 8 caracteres") String segredo,
        Boolean ativo) {

    public PedidoCliente {
        if (ativo == null) {
            ativo = true;
        }
    }
}
