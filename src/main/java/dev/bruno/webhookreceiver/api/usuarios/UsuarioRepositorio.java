package dev.bruno.webhookreceiver.api.usuarios;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Usuarios do console no banco (V2: usuario/usuario_perfil). O hash BCrypt vem
 * pronto de quem chama - o repositorio nunca ve senha em texto.
 */
@Repository
public class UsuarioRepositorio {

    /** array_agg + FILTER: usuario sem perfil vira array vazio, nao nulo. */
    private static final String CONSULTA = """
            SELECT u.id, u.nome, u.ativo, u.criado_em, u.atualizado_em,
                   COALESCE(array_agg(p.nome ORDER BY p.nome) FILTER (WHERE p.nome IS NOT NULL), '{}') AS perfis
            FROM usuario u
            LEFT JOIN usuario_perfil up ON up.usuario_id = u.id
            LEFT JOIN perfil p ON p.id = up.perfil_id
            """;

    private static final RowMapper<UsuarioResumo> MAPEADOR = (rs, n) -> new UsuarioResumo(
            rs.getLong("id"),
            rs.getString("nome"),
            rs.getBoolean("ativo"),
            perfis(rs),
            rs.getObject("criado_em", OffsetDateTime.class),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public UsuarioRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<UsuarioResumo> listar() {
        return jdbc.query(CONSULTA + " GROUP BY u.id ORDER BY u.nome", Map.of(), MAPEADOR);
    }

    public Optional<UsuarioResumo> buscar(long id) {
        return jdbc.query(CONSULTA + " WHERE u.id = :id GROUP BY u.id", Map.of("id", id), MAPEADOR)
                .stream()
                .findFirst();
    }

    public Optional<UsuarioAutenticacao> buscarPorNome(String nome) {
        // Consulta propria: o hash so e lido no login, nunca na listagem.
        return jdbc.query("""
                        SELECT u.nome, u.senha_hash, u.ativo,
                               COALESCE(array_agg(p.nome ORDER BY p.nome)
                                        FILTER (WHERE p.nome IS NOT NULL), '{}') AS perfis
                        FROM usuario u
                        LEFT JOIN usuario_perfil up ON up.usuario_id = u.id
                        LEFT JOIN perfil p ON p.id = up.perfil_id
                        WHERE u.nome = :nome
                        GROUP BY u.id
                        """,
                        Map.of("nome", nome),
                        (rs, n) -> new UsuarioAutenticacao(rs.getString("nome"),
                                rs.getString("senha_hash"), rs.getBoolean("ativo"), perfis(rs)))
                .stream()
                .findFirst();
    }

    public long contar() {
        return jdbc.queryForObject("SELECT count(*) FROM usuario", Map.of(), Long.class);
    }

    @Transactional
    public long criar(String nome, String senhaHash, boolean ativo, List<String> perfis) {
        Long id;
        try {
            id = jdbc.queryForObject("""
                    INSERT INTO usuario (nome, senha_hash, ativo)
                    VALUES (:nome, :senhaHash, :ativo)
                    RETURNING id
                    """,
                    new MapSqlParameterSource()
                            .addValue("nome", nome)
                            .addValue("senhaHash", senhaHash)
                            .addValue("ativo", ativo),
                    Long.class);
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "usuario ja cadastrado: " + nome);
        }
        sincronizarPerfis(id, perfis);
        return id;
    }

    /** Atualiza so o que veio; perfil invalido derruba a transacao inteira. */
    @Transactional
    public void atualizar(long id, String senhaHash, Boolean ativo, List<String> perfis) {
        var params = new MapSqlParameterSource("id", id);
        var sets = new ArrayList<String>();
        if (senhaHash != null) {
            sets.add("senha_hash = :senhaHash");
            params.addValue("senhaHash", senhaHash);
        }
        if (ativo != null) {
            sets.add("ativo = :ativo");
            params.addValue("ativo", ativo);
        }
        if (!sets.isEmpty()) {
            sets.add("atualizado_em = now()");
            int linhas = jdbc.update(
                    "UPDATE usuario SET " + String.join(", ", sets) + " WHERE id = :id", params);
            if (linhas == 0) {
                throw naoEncontrado(id);
            }
        } else if (buscar(id).isEmpty()) {
            throw naoEncontrado(id);
        }
        if (perfis != null) {
            sincronizarPerfis(id, perfis);
        }
    }

    private void sincronizarPerfis(long usuarioId, List<String> perfis) {
        jdbc.update("DELETE FROM usuario_perfil WHERE usuario_id = :id", Map.of("id", usuarioId));
        if (perfis == null) {
            return;
        }
        for (String perfil : perfis) {
            int linhas = jdbc.update("""
                    INSERT INTO usuario_perfil (usuario_id, perfil_id)
                    SELECT :usuarioId, id FROM perfil WHERE nome = :perfil
                    """, Map.of("usuarioId", usuarioId, "perfil", perfil));
            if (linhas == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "perfil invalido: " + perfil + " (use ADMIN ou OPERADOR)");
            }
        }
    }

    private static List<String> perfis(ResultSet rs) throws SQLException {
        var array = rs.getArray("perfis");
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }

    private static ResponseStatusException naoEncontrado(long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "usuario " + id + " nao encontrado");
    }
}
