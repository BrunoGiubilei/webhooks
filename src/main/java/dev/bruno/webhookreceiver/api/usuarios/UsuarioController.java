package dev.bruno.webhookreceiver.api.usuarios;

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

/** Usuarios do console: so ADMIN (regra no SegurancaConfig). Nunca devolve hash. */
@RestController
@RequestMapping("/api/usuarios")
public class UsuarioController {

    private final UsuarioRepositorio repositorio;
    private final UsuarioServico servico;

    public UsuarioController(UsuarioRepositorio repositorio, UsuarioServico servico) {
        this.repositorio = repositorio;
        this.servico = servico;
    }

    @GetMapping
    public List<UsuarioResumo> listar() {
        return repositorio.listar();
    }

    @PostMapping
    public ResponseEntity<UsuarioResumo> criar(@Valid @RequestBody PedidoUsuario pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servico.criar(pedido));
    }

    @PutMapping("/{id}")
    public UsuarioResumo atualizar(
            @PathVariable long id, @Valid @RequestBody AtualizacaoUsuario atualizacao) {
        return servico.atualizar(id, atualizacao);
    }
}
