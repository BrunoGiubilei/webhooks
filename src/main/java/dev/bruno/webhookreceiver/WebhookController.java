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
            @RequestBody String body) {

        var resultado = recebimento.receber(empresa, erp, evento, body, assinatura);
        return switch (resultado) {
            case ACEITO -> ResponseEntity.accepted().build();
            // Segredo desconhecido e assinatura errada respondem igual: quem tenta
            // adivinhar não descobre qual dos dois falhou.
            case SEGREDO_DESCONHECIDO, ASSINATURA_INVALIDA ->
                    ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        };
    }
}
