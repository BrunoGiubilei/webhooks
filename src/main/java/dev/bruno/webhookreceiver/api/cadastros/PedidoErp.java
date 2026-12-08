package dev.bruno.webhookreceiver.api.cadastros;

import jakarta.validation.constraints.NotBlank;

/** Cadastro/atualizacao de ERP (PUT substitui o registro inteiro). */
public record PedidoErp(
        @NotBlank String codigo,
        @NotBlank String nome,
        Boolean ativo) {

    public PedidoErp {
        if (ativo == null) {
            ativo = true;
        }
    }
}
