package dev.bruno.webhookreceiver.api.produtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Cadastro de produto. O par empresa + sku identifica o produto no evento ESTOQUE. */
public record PedidoProduto(
        @NotNull Long empresaId,
        @NotBlank String sku,
        String codbarras,
        @NotBlank String nome,
        String unidade,
        Boolean ativo) {

    public PedidoProduto {
        if (unidade == null || unidade.isBlank()) {
            unidade = "UN";
        }
        if (ativo == null) {
            ativo = true;
        }
    }
}
