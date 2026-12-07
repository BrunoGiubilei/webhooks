package dev.bruno.webhookreceiver;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuração do domínio de webhooks, ligada ao prefixo "webhook" do
 * application.yml. Record = imutável, binding por construtor, sem setters.
 */
@Validated
@ConfigurationProperties("webhook")
public record WebhookProperties(
        @NotBlank String segredo,
        @Valid Retry retry,
        boolean exigirCliente) {

    public record Retry(@Min(0) long intervaloMs, @Min(0) long maxTentativas) {
    }
}
