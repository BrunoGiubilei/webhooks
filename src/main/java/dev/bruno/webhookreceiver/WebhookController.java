package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Value;

@RestController
@RequestMapping("/webhooks")
class WebhookController {

    private final KafkaTemplate<String, String> kafka;
    private final String segredo;

    WebhookController(KafkaTemplate<String, String> kafka,
                      @Value("${webhook.segredo}") String segredo) {
        this.kafka = kafka;
        this.segredo = segredo;
    }

    @PostMapping
    ResponseEntity<Void> receber(
            @RequestHeader("X-Signature") String assinatura,
            @RequestHeader("X-Empresa") String empresa,
            @RequestHeader("X-Erp") String erp,
            @RequestHeader("X-Evento") String evento,
            @RequestBody String body) throws Exception {

        String esperada = hmacSha256(segredo, body);
        boolean valida = MessageDigest.isEqual(
                esperada.getBytes(UTF_8), assinatura.getBytes(UTF_8));
        if (!valida) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        String chave = empresa + "_" + erp + "_" + evento;
        kafka.send("webhooks", chave, body);
        return ResponseEntity.accepted().build();
    }

    static String hmacSha256(String segredo, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(segredo.getBytes(UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(UTF_8)));
    }
}
