package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/webhooks")
class WebhookController {

    private final KafkaTemplate<String, String> kafka;
    private final SegredoService segredos;

    WebhookController(KafkaTemplate<String, String> kafka, SegredoService segredos) {
        this.kafka = kafka;
        this.segredos = segredos;
    }

    @PostMapping
    ResponseEntity<Void> receber(
            @RequestHeader("X-Signature") String assinatura,
            @RequestHeader("X-Empresa") String empresa,
            @RequestHeader("X-Erp") String erp,
            @RequestHeader("X-Evento") String evento,
            @RequestBody String body) throws Exception {

        // Cliente cadastrado tem segredo proprio; sem cadastro, o global vale
        // enquanto webhook.exigir-cliente=false. Modo estrito devolve 401.
        var segredo = segredos.buscar(empresa, erp);
        if (segredo.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        String esperada = AssinaturaHmac.assinar(segredo.get(), body);
        boolean valida = MessageDigest.isEqual(
                esperada.getBytes(UTF_8), assinatura.getBytes(UTF_8));
        if (!valida) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        String chave = empresa + "_" + erp + "_" + evento;
        kafka.send("webhooks", chave, body);
        return ResponseEntity.accepted().build();
    }
}
