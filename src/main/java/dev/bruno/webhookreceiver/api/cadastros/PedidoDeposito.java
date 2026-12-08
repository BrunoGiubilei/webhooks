package dev.bruno.webhookreceiver.api.cadastros;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Cadastro de deposito (o codigo e o que aparece no payload ESTOQUE). */
public record PedidoDeposito(
        @NotNull Long empresaId,
        @NotBlank String codigo,
        @NotBlank String nome,
        Boolean ativo) {

    public PedidoDeposito {
        if (ativo == null) {
            ativo = true;
        }
    }
}
