package dev.bruno.webhookreceiver.api;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cadastro de integracoes (empresa/ERP) e rotacao do segredo HMAC. So ADMIN. */
@RestController
@RequestMapping("/api/integracoes")
public class IntegracaoController {

    private final IntegracaoRepositorio repositorio;

    public IntegracaoController(IntegracaoRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<IntegracaoResumo> listar() {
        return repositorio.listar();
    }

    @PostMapping
    public ResponseEntity<IntegracaoCriada> criar(@Valid @RequestBody PedidoIntegracao pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criar(pedido));
    }

    @PutMapping("/{id}")
    public IntegracaoResumo atualizar(
            @PathVariable long id,
            @Valid @RequestBody AtualizacaoIntegracao atualizacao) {
        return repositorio.atualizar(id, atualizacao);
    }
}
