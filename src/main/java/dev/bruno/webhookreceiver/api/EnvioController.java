package dev.bruno.webhookreceiver.api;

import dev.bruno.webhookreceiver.ServicoRecebimento;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Envio de webhook pelo console autenticado: a API resolve o segredo da
 * integracao, assina e publica. O console nunca recebe o segredo.
 */
@RestController
@RequestMapping("/api/webhooks")
public class EnvioController {

    private final ServicoRecebimento recebimento;
    private final ValidadorVenda validador;

    public EnvioController(ServicoRecebimento recebimento, ValidadorVenda validador) {
        this.recebimento = recebimento;
        this.validador = validador;
    }

    @PostMapping
    public ResponseEntity<Void> enviar(@Valid @RequestBody PedidoEnvio pedido) {
        // Borda: contrato incompleto vira 422 ja aqui, antes do Kafka.
        validador.validar(pedido.evento(), pedido.body());
        var resultado = recebimento.enviar(
                pedido.empresa(), pedido.erp(), pedido.evento(), pedido.body());
        return switch (resultado) {
            case ACEITO -> ResponseEntity.accepted().build();
            case SEGREDO_DESCONHECIDO -> throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "integracao nao cadastrada: " + pedido.empresa() + "/" + pedido.erp());
            // Impossível no envio interno (a assinatura e o timestamp são gerados
            // aqui): 500 se acontecer.
            case ASSINATURA_INVALIDA, ASSINATURA_EXPIRADA -> throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "assinatura interna invalida");
            // Kafka não confirmou a entrega: o cliente do console pode tentar de novo.
            case INDISPONIVEL -> throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "kafka indisponivel");
        };
    }
}
