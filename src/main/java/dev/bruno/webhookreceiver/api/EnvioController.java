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
 * Envio de webhook pelo console autenticado: a API resolve o segredo do
 * cliente, assina e publica. O console nunca recebe o segredo.
 */
@RestController
@RequestMapping("/api/webhooks")
public class EnvioController {

    private final ServicoRecebimento recebimento;

    public EnvioController(ServicoRecebimento recebimento) {
        this.recebimento = recebimento;
    }

    @PostMapping
    public ResponseEntity<Void> enviar(@Valid @RequestBody PedidoEnvio pedido) {
        var resultado = recebimento.enviar(
                pedido.empresa(), pedido.erp(), pedido.evento(), pedido.body());
        return switch (resultado) {
            case ACEITO -> ResponseEntity.accepted().build();
            case SEGREDO_DESCONHECIDO -> throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "cliente nao cadastrado: " + pedido.empresa() + "/" + pedido.erp());
            // Impossível no envio interno (a assinatura é gerada aqui): 500 se acontecer.
            case ASSINATURA_INVALIDA -> throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "assinatura interna invalida");
        };
    }
}
