package dev.bruno.webhookreceiver.api.usuarios;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Regras de usuario: a senha em texto vira BCrypt aqui, antes do SQL. Quem lê
 * nunca recebe o hash de volta (UsuarioResumo).
 */
@Service
public class UsuarioServico {

    private final UsuarioRepositorio repositorio;
    private final PasswordEncoder senhas;

    public UsuarioServico(UsuarioRepositorio repositorio, PasswordEncoder senhas) {
        this.repositorio = repositorio;
        this.senhas = senhas;
    }

    public UsuarioResumo criar(PedidoUsuario pedido) {
        long id = repositorio.criar(pedido.nome().trim(), senhas.encode(pedido.senha()),
                pedido.ativo(), pedido.perfis());
        return repositorio.buscar(id).orElseThrow();
    }

    public UsuarioResumo atualizar(long id, AtualizacaoUsuario atualizacao) {
        String hash = atualizacao.senha() == null || atualizacao.senha().isBlank()
                ? null
                : senhas.encode(atualizacao.senha());
        repositorio.atualizar(id, hash, atualizacao.ativo(), atualizacao.perfis());
        return repositorio.buscar(id).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "usuario " + id + " nao encontrado"));
    }
}
