package dev.bruno.webhookreceiver.api;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Controle da simulacao de carga: iniciar, consultar e parar. */
@RestController
@RequestMapping("/api/simulacao")
public class SimulacaoController {

    private final SimulacaoServico servico;

    public SimulacaoController(SimulacaoServico servico) {
        this.servico = servico;
    }

    @PostMapping
    public ResponseEntity<EstadoSimulacao> iniciar(@Valid @RequestBody PedidoSimulacao pedido) {
        return ResponseEntity.accepted().body(servico.iniciar(pedido));
    }

    @GetMapping
    public EstadoSimulacao estado() {
        return servico.estado();
    }

    @DeleteMapping
    public EstadoSimulacao parar() {
        return servico.parar();
    }
}
