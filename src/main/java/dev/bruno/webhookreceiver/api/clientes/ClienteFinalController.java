package dev.bruno.webhookreceiver.api.clientes;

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

/**
 * Cadastro de clientes finais por empresa. Leitura autenticada, escrita ADMIN
 * (regra no SegurancaConfig).
 */
@RestController
@RequestMapping("/api/clientes-finais")
public class ClienteFinalController {

    private final ClienteFinalRepositorio repositorio;

    public ClienteFinalController(ClienteFinalRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<ClienteFinalResumo> listar(@RequestParam(required = false) Long empresaId) {
        return repositorio.listar(empresaId);
    }

    @GetMapping("/{id}")
    public ClienteFinalResumo detalhar(@PathVariable long id) {
        return repositorio.buscar(id).orElseThrow(
                () -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "cliente final " + id + " nao encontrado"));
    }

    @PostMapping
    public ResponseEntity<ClienteFinalResumo> criar(@Valid @RequestBody PedidoClienteFinal pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criar(pedido));
    }

    @PutMapping("/{id}")
    public ClienteFinalResumo atualizar(
            @PathVariable long id, @RequestBody AtualizacaoClienteFinal atualizacao) {
        return repositorio.atualizar(id, atualizacao);
    }
}
