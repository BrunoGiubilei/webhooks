package dev.bruno.webhookreceiver;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receptor externo de webhooks (o que o ERP chama). A autenticação aqui é o
 * HMAC; validação e publicação ficam no {@link ServicoRecebimento}.
 *
 * <p>Sem {@code X-Signature-Version} o pedido é tratado como v1 (só body), o
 * que mantém integrações antigas funcionando enquanto migram. A v2 usa
 * {@code X-Timestamp} (epoch em segundos) e assina também os identificadores.
 */
@RestController
@RequestMapping("/webhooks")
class WebhookController {

    private final ServicoRecebimento recebimento;

    WebhookController(ServicoRecebimento recebimento) {
        this.recebimento = recebimento;
    }

    @PostMapping
    ResponseEntity<Void> receber(
            @RequestHeader("X-Signature") String assinatura,
            @RequestHeader("X-Empresa") String empresa,
            @RequestHeader("X-Erp") String erp,
            @RequestHeader("X-Evento") String evento,
            @RequestHeader(value = "X-Timestamp", required = false) Long timestamp,
            @RequestHeader(value = "X-Signature-Version", defaultValue = "v1") String versao,
            @RequestBody String body) {

        var resultado =
                recebimento.receber(empresa, erp, evento, timestamp, versao, body, assinatura);
        return switch (resultado) {
            case ACEITO -> ResponseEntity.accepted().build();
            // Kafka não confirmou a entrega: o ERP deve reenviar (a idempotência
            // do consumidor torna o reenvio seguro).
            case INDISPONIVEL -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
            // Segredo desconhecido, assinatura errada e timestamp fora da janela
            // respondem igual: quem tenta adivinhar não descobre qual falhou.
            case SEGREDO_DESCONHECIDO, ASSINATURA_INVALIDA, ASSINATURA_EXPIRADA ->
                    ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        };
    }
}
