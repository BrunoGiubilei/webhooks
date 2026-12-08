package dev.bruno.webhookreceiver.api.cadastros;

import jakarta.validation.constraints.NotBlank;

/**
 * Cadastro/atualizacao de empresa. O PUT substitui o registro inteiro: campo
 * omitido volta ao default (booleano null vira false/true).
 */
public record PedidoEmpresa(
        @NotBlank String nome,
        String cnpj,
        Boolean permitirEstoqueNegativo,
        Boolean ativo) {

    public PedidoEmpresa {
        if (permitirEstoqueNegativo == null) {
            permitirEstoqueNegativo = false;
        }
        if (ativo == null) {
            ativo = true;
        }
    }
}
