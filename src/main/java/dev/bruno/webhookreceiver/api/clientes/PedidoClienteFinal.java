package dev.bruno.webhookreceiver.api.clientes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Cadastro manual de cliente final pelo console. O documento aceita
 * pontuacao (e normalizado); o status omitido vira PROVISORIO.
 */
public record PedidoClienteFinal(
        @NotNull Long empresaId,
        @NotBlank String documento,
        @NotBlank String nome,
        String clienteExternoId,
        String status) {
}
