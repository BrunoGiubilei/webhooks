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

/** Cadastro de clientes (empresa/ERP) e rotacao do segredo HMAC. So ADMIN. */
@RestController
@RequestMapping("/api/clientes")
public class ClienteController {

    private final ClienteRepositorio repositorio;

    public ClienteController(ClienteRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<ClienteResumo> listar() {
        return repositorio.listar();
    }

    @PostMapping
    public ResponseEntity<ClienteCriado> criar(@Valid @RequestBody PedidoCliente pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criar(pedido));
    }

    @PutMapping("/{id}")
    public ClienteResumo atualizar(
            @PathVariable long id,
            @Valid @RequestBody AtualizacaoCliente atualizacao) {
        return repositorio.atualizar(id, atualizacao);
    }
}
