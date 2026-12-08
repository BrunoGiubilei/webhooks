package dev.bruno.webhookreceiver.api.cadastros;

import jakarta.validation.constraints.NotBlank;

/** Cadastro/atualizacao de evento do catalogo (PUT substitui o registro inteiro). */
public record PedidoEventoCatalogo(
        @NotBlank String codigo,
        @NotBlank String nome,
        String descricao,
        Boolean ativo) {

    public PedidoEventoCatalogo {
        if (ativo == null) {
            ativo = true;
        }
    }
}
