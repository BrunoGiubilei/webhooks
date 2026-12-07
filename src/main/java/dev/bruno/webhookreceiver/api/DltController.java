package dev.bruno.webhookreceiver.api;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** DLT do console: listar o que falhou e republicar uma mensagem na origem. */
@RestController
@RequestMapping("/api/dlt")
public class DltController {

    private final DltServico servico;

    public DltController(DltServico servico) {
        this.servico = servico;
    }

    @GetMapping
    public List<MensagemDlt> listar(@RequestParam(defaultValue = "50") int limite) {
        return servico.listar(limite);
    }

    @PostMapping("/{id}/reprocessar")
    public ResponseEntity<ResultadoReprocessamento> reprocessar(@PathVariable String id) {
        return ResponseEntity.accepted().body(servico.reprocessar(id));
    }
}
