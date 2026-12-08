package dev.bruno.webhookreceiver.api;

import jakarta.validation.constraints.Size;

/** Alteracao parcial: rotacionar segredo e/ou ativar/desativar. Campos nulos ficam como estao. */
public record AtualizacaoIntegracao(
        @Size(min = 8, message = "segredo precisa de ao menos 8 caracteres") String segredo,
        Boolean ativo) {
}
