package dev.bruno.webhookreceiver.api.produtos;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Produtos do modelo ERP: leitura autenticada, escrita ADMIN (SegurancaConfig). */
@RestController
@RequestMapping("/api/produtos")
public class ProdutoController {

    private final ProdutoRepositorio repositorio;

    public ProdutoController(ProdutoRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<ProdutoResumo> listar(@RequestParam(required = false) Long empresaId) {
        return repositorio.listar(empresaId);
    }

    @GetMapping("/{id}")
    public ProdutoResumo detalhar(@PathVariable long id) {
        return repositorio.buscar(id).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "produto " + id + " nao encontrado"));
    }

    @PostMapping
    public ResponseEntity<ProdutoResumo> criar(@Valid @RequestBody PedidoProduto pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criar(pedido));
    }

    @PutMapping("/{id}")
    public ProdutoResumo atualizar(
            @PathVariable long id, @RequestBody AtualizacaoProduto atualizacao) {
        return repositorio.atualizar(id, atualizacao);
    }
}
