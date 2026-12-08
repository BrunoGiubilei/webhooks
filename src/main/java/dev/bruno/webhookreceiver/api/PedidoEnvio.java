package dev.bruno.webhookreceiver.api;

import jakarta.validation.constraints.NotBlank;

/**
 * Envio de webhook pelo console. O body vai como texto (não como objeto JSON):
 * a assinatura HMAC cobre os bytes exatos que serão publicados no Kafka.
 */
public record PedidoEnvio(
        @NotBlank String empresa,
        @NotBlank String erp,
        @NotBlank String evento,
        @NotBlank String body) {
}
