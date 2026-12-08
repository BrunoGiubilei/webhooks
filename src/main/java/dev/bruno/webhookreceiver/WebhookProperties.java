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
        boolean exigirIntegracao,
        @Valid Vendas vendas) {

    /** Defaults para quem constrói o record em teste (yml sempre traz os valores). */
    public WebhookProperties {
        if (vendas == null) {
            vendas = new Vendas(false);
        }
    }

    public record Retry(@Min(0) long intervaloMs, @Min(0) long maxTentativas) {
    }

    /**
     * Regras do evento de venda. {@code exigirClienteFinal=false} aceita venda
     * sem cliente identificado (snapshot textual apenas); {@code true} manda
     * para a DLT quando não há documento nem cliente externo cadastrado.
     */
    public record Vendas(boolean exigirClienteFinal) {
    }
}
