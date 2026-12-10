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
        @Valid Assinatura assinatura,
        @Valid Publicacao publicacao,
        boolean exigirIntegracao,
        @Valid Vendas vendas) {

    /** Defaults para quem constrói o record em teste (yml sempre traz os valores). */
    public WebhookProperties {
        if (vendas == null) {
            vendas = new Vendas(false);
        }
        if (assinatura == null) {
            assinatura = new Assinatura(true, 300);
        }
        if (publicacao == null) {
            publicacao = new Publicacao(5000);
        }
    }

    public record Retry(@Min(0) long intervaloMs, @Min(0) long maxTentativas) {
    }

    /**
     * Regras da assinatura HMAC. {@code aceitarV1} mantém a fórmula antiga (só
     * body) enquanto as integrações migram; {@code janelaSegundos} é a tolerância
     * do timestamp da v2 contra replay.
     */
    public record Assinatura(boolean aceitarV1, @Min(1) long janelaSegundos) {
    }

    /**
     * Quanto o receptor espera o ack do Kafka antes de responder 202. Estourou
     * (ou o broker recusou) -> 503, para o ERP reenviar em vez de achar que foi.
     */
    public record Publicacao(@Min(1) long timeoutMs) {
    }

    /**
     * Regras do evento de venda. {@code exigirClienteFinal=false} aceita venda
     * sem cliente identificado (snapshot textual apenas); {@code true} manda
     * para a DLT quando não há documento nem cliente externo cadastrado.
     */
    public record Vendas(boolean exigirClienteFinal) {
    }
}
