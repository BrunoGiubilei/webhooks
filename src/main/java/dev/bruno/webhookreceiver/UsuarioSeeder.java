package dev.bruno.webhookreceiver;

import dev.bruno.webhookreceiver.api.usuarios.UsuarioRepositorio;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Cria os usuarios iniciais (admin/operador) só se a tabela estiver vazia.
 * As senhas vêm de env (defaults de estudo) e o hash BCrypt é feito em runtime:
 * o yml nunca guarda hash nem senha de usuario já cadastrado.
 */
@Component
class UsuarioSeeder implements ApplicationRunner {

    private final UsuarioRepositorio repositorio;
    private final PasswordEncoder senhas;
    private final String senhaAdmin;
    private final String senhaOperador;

    UsuarioSeeder(
            UsuarioRepositorio repositorio,
            PasswordEncoder senhas,
            @Value("${console.seed.admin-senha:admin123}") String senhaAdmin,
            @Value("${console.seed.operador-senha:operador123}") String senhaOperador) {
        this.repositorio = repositorio;
        this.senhas = senhas;
        this.senhaAdmin = senhaAdmin;
        this.senhaOperador = senhaOperador;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (repositorio.contar() > 0) {
            return;
        }
        try {
            repositorio.criar("admin", senhas.encode(senhaAdmin), true, List.of("ADMIN", "OPERADOR"));
            repositorio.criar("operador", senhas.encode(senhaOperador), true, List.of("OPERADOR"));
            System.out.println("usuarios iniciais criados (admin/operador)");
        } catch (DuplicateKeyException outraInstancia) {
            // duas instancias subiram juntas: a outra semeou primeiro
        }
    }
}
