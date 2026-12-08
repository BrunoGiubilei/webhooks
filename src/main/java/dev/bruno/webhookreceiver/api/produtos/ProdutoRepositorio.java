package dev.bruno.webhookreceiver.api.produtos;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

/** Cadastro de produtos por empresa (o ESTOQUE resolve produto por sku ou codbarras). */
@Repository
public class ProdutoRepositorio {

    private static final String CONSULTA = """
            SELECT p.id, p.empresa_id, e.nome AS empresa, p.sku, p.codbarras, p.nome,
                   p.unidade, p.ativo, p.criado_em, p.atualizado_em
            FROM produto p
            JOIN empresa e ON e.id = p.empresa_id
            """;

    private static final RowMapper<ProdutoResumo> MAPEADOR = (rs, n) -> new ProdutoResumo(
            rs.getLong("id"),
            rs.getLong("empresa_id"),
            rs.getString("empresa"),
            rs.getString("sku"),
            rs.getString("codbarras"),
            rs.getString("nome"),
            rs.getString("unidade"),
            rs.getBoolean("ativo"),
            rs.getObject("criado_em", OffsetDateTime.class),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public ProdutoRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ProdutoResumo> listar(Long empresaId) {
        String filtro = empresaId == null ? "" : " WHERE p.empresa_id = :empresaId";
        return jdbc.query(CONSULTA + filtro + " ORDER BY e.nome, p.sku",
                new MapSqlParameterSource("empresaId", empresaId), MAPEADOR);
    }

    public Optional<ProdutoResumo> buscar(long id) {
        return jdbc.query(CONSULTA + " WHERE p.id = :id", Map.of("id", id), MAPEADOR)
                .stream()
                .findFirst();
    }

    public ProdutoResumo criar(PedidoProduto pedido) {
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO produto (empresa_id, sku, codbarras, nome, unidade, ativo)
                    VALUES (:empresaId, :sku, :codbarras, :nome, :unidade, :ativo)
                    RETURNING id
                    """,
                    parametros(pedido), Long.class);
            return buscar(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "produto ja cadastrado (sku ou codbarras): " + pedido.sku());
        } catch (DataIntegrityViolationException erro) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "empresa " + pedido.empresaId() + " nao encontrada");
        }
    }

    public ProdutoResumo atualizar(long id, AtualizacaoProduto atualizacao) {
        var sets = new ArrayList<String>();
        var params = new MapSqlParameterSource("id", id);
        if (atualizacao.codbarras() != null) {
            sets.add("codbarras = :codbarras");
            params.addValue("codbarras", atualizacao.codbarras().isBlank()
                    ? null : atualizacao.codbarras().trim());
        }
        if (atualizacao.nome() != null && !atualizacao.nome().isBlank()) {
            sets.add("nome = :nome");
            params.addValue("nome", atualizacao.nome().trim());
        }
        if (atualizacao.unidade() != null && !atualizacao.unidade().isBlank()) {
            sets.add("unidade = :unidade");
            params.addValue("unidade", atualizacao.unidade().trim());
        }
        if (atualizacao.ativo() != null) {
            sets.add("ativo = :ativo");
            params.addValue("ativo", atualizacao.ativo());
        }
        if (!sets.isEmpty()) {
            sets.add("atualizado_em = now()");
            try {
                int linhas = jdbc.update(
                        "UPDATE produto SET " + String.join(", ", sets) + " WHERE id = :id", params);
                if (linhas == 0) {
                    throw naoEncontrado(id);
                }
            } catch (DuplicateKeyException erro) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "codbarras ja usado por outro produto da empresa");
            }
        }
        return buscar(id).orElseThrow(() -> naoEncontrado(id));
    }

    private MapSqlParameterSource parametros(PedidoProduto pedido) {
        return new MapSqlParameterSource()
                .addValue("empresaId", pedido.empresaId())
                .addValue("sku", pedido.sku().trim())
                .addValue("codbarras", pedido.codbarras() == null || pedido.codbarras().isBlank()
                        ? null : pedido.codbarras().trim())
                .addValue("nome", pedido.nome().trim())
                .addValue("unidade", pedido.unidade())
                .addValue("ativo", pedido.ativo());
    }

    private static ResponseStatusException naoEncontrado(long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "produto " + id + " nao encontrado");
    }
}
