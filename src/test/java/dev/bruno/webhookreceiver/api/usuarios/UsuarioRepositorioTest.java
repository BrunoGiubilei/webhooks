package dev.bruno.webhookreceiver.api.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Integracao com o Postgres de verdade (precisa do docker compose): o SQL do
 * login e da transacao nao aparece em teste com mock - e foi exatamente um
 * mapeamento errado de coluna que passou despercebido antes.
 */
@SpringBootTest
class UsuarioRepositorioTest {

    @Autowired
    private UsuarioRepositorio repositorio;

    @Autowired
    private JdbcTemplate jdbc;

    private String nome;

    @AfterEach
    void limpar() {
        if (nome != null) {
            jdbc.update("DELETE FROM usuario WHERE nome = ?", nome);
        }
    }

    @Test
    void buscaPorNomeTrazSenhaHashEPerfis() {
        nome = "teste_" + UUID.randomUUID().toString().substring(0, 8);
        repositorio.criar(nome, "$2a$10$hashDeTeste", true, List.of("OPERADOR"));

        var usuario = repositorio.buscarPorNome(nome).orElseThrow();

        assertThat(usuario.nome()).isEqualTo(nome);
        assertThat(usuario.senhaHash()).isEqualTo("$2a$10$hashDeTeste");
        assertThat(usuario.ativo()).isTrue();
        assertThat(usuario.perfis()).containsExactly("OPERADOR");
    }

    @Test
    void perfilInvalidoDerrubaACriacaoInteira() {
        nome = "teste_" + UUID.randomUUID().toString().substring(0, 8);

        assertThatThrownBy(() -> repositorio.criar(nome, "hash", true, List.of("NAOEXISTE")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("perfil invalido");

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM usuario WHERE nome = ?", Integer.class, nome)).isZero();
    }
}
