package dev.bruno.webhookreceiver.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Cadastro de integracao. `segredo` vazio = a API gera um e devolve uma unica
 * vez (padrao de API key); `ativo` omitido vira true.
 */
public record PedidoIntegracao(
        @NotBlank String empresa,
        @NotBlank String erp,
        @Size(min = 8, message = "segredo precisa de ao menos 8 caracteres") String segredo,
        Boolean ativo) {

    public PedidoIntegracao {
        if (segredo != null && segredo.isBlank()) {
            segredo = null;
        }
        if (ativo == null) {
            ativo = true;
        }
    }
}
