package dev.bruno.webhookreceiver.api;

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
import org.springframework.web.server.ResponseStatusException;

/**
 * Cadastro de clientes e leitura do segredo HMAC usado na entrada.
 *
 * <p>Desde a V2, cliente referencia os cadastros empresa/erp por FK; o console
 * continua vendo os nomes (join) e a API aceita texto na criacao (o cadastro e
 * criado sob demanda ate a fase 3 trazer os seletores).
 */
@Repository
public class ClienteRepositorio {

    private static final String CONSULTA = """
            SELECT c.id, e.nome AS empresa, r.codigo AS erp, c.ativo, c.segredo,
                   c.criado_em, c.atualizado_em
            FROM cliente c
            JOIN empresa e ON e.id = c.empresa_id
            JOIN erp r ON r.id = c.erp_id
            """;

    private static final RowMapper<ClienteResumo> MAPEADOR = (rs, n) -> new ClienteResumo(
            rs.getLong("id"),
            rs.getString("empresa"),
            rs.getString("erp"),
            rs.getBoolean("ativo"),
            mascarar(rs.getString("segredo")),
            rs.getObject("criado_em", OffsetDateTime.class),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public ClienteRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Segredo vigente do par empresa/ERP, se o cliente existe e esta ativo. */
    public Optional<String> segredoAtivo(String empresa, String erp) {
        return jdbc.query(
                        """
                        SELECT c.segredo FROM cliente c
                        JOIN empresa e ON e.id = c.empresa_id
                        JOIN erp r ON r.id = c.erp_id
                        WHERE e.nome = :empresa AND r.codigo = :erp AND c.ativo
                        """,
                        Map.of("empresa", empresa, "erp", erp),
                        (rs, n) -> rs.getString(1))
                .stream()
                .findFirst();
    }

    public List<ClienteResumo> listar() {
        return jdbc.query(CONSULTA + " ORDER BY e.nome, r.codigo", Map.of(), MAPEADOR);
    }

    public Optional<ClienteResumo> buscar(long id) {
        return jdbc.query(CONSULTA + " WHERE c.id = :id", Map.of("id", id), MAPEADOR)
                .stream()
                .findFirst();
    }

    public ClienteResumo criar(PedidoCliente pedido) {
        long empresaId = resolverEmpresa(pedido.empresa().trim());
        long erpId = resolverErp(pedido.erp().trim());
        var params = new MapSqlParameterSource()
                .addValue("empresaId", empresaId)
                .addValue("erpId", erpId)
                .addValue("segredo", pedido.segredo())
                .addValue("ativo", pedido.ativo());
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO cliente (empresa_id, erp_id, segredo, ativo)
                    VALUES (:empresaId, :erpId, :segredo, :ativo)
                    RETURNING id
                    """,
                    params, Long.class);
            return buscar(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "cliente ja cadastrado: " + pedido.empresa() + "/" + pedido.erp());
        }
    }

    public ClienteResumo atualizar(long id, AtualizacaoCliente atualizacao) {
        var sets = new ArrayList<String>();
        var params = new MapSqlParameterSource("id", id);
        if (atualizacao.segredo() != null) {
            sets.add("segredo = :segredo");
            params.addValue("segredo", atualizacao.segredo());
        }
        if (atualizacao.ativo() != null) {
            sets.add("ativo = :ativo");
            params.addValue("ativo", atualizacao.ativo());
        }
        if (!sets.isEmpty()) {
            sets.add("atualizado_em = now()");
            int linhas = jdbc.update(
                    "UPDATE cliente SET " + String.join(", ", sets) + " WHERE id = :id", params);
            if (linhas == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "cliente " + id + " nao encontrado");
            }
        }
        return buscar(id).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "cliente " + id + " nao encontrado"));
    }

    /**
     * Cadastro criado sob demanda na criacao do cliente. O upsert com RETURNING
     * e atomico: duas requisicoes concorrentes com o mesmo nome nao duplicam.
     */
    private long resolverEmpresa(String nome) {
        return jdbc.queryForObject(
                """
                INSERT INTO empresa (nome) VALUES (:nome)
                ON CONFLICT (nome) DO UPDATE SET nome = EXCLUDED.nome
                RETURNING id
                """,
                Map.of("nome", nome), Long.class);
    }

    private long resolverErp(String codigo) {
        return jdbc.queryForObject(
                """
                INSERT INTO erp (codigo, nome) VALUES (:codigo, :codigo)
                ON CONFLICT (codigo) DO UPDATE SET codigo = EXCLUDED.codigo
                RETURNING id
                """,
                Map.of("codigo", codigo), Long.class);
    }

    /** Mostra so o comeco e o fim: o suficiente para identificar, nao para usar. */
    public static String mascarar(String segredo) {
        if (segredo == null || segredo.length() <= 4) {
            return "****";
        }
        return segredo.substring(0, 2) + "****" + segredo.substring(segredo.length() - 2);
    }
}
