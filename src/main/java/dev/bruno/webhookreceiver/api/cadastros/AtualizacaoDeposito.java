package dev.bruno.webhookreceiver.api.cadastros;

import jakarta.validation.constraints.NotBlank;

/**
 * Atualizacao de deposito: a empresa dona nao muda depois de criado (mover o
 * deposito quebraria a consistencia produto.empresa x deposito.empresa).
 */
public record AtualizacaoDeposito(
        @NotBlank String codigo,
        @NotBlank String nome,
        Boolean ativo) {
}
