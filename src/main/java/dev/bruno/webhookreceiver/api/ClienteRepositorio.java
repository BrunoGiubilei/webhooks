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

/** Cadastro de clientes e leitura do segredo HMAC usado na entrada. */
@Repository
public class ClienteRepositorio {

    private static final String COLUNAS = "id, empresa, erp, ativo, segredo, criado_em, atualizado_em";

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
                        "SELECT segredo FROM cliente WHERE empresa = :empresa AND erp = :erp AND ativo",
                        Map.of("empresa", empresa, "erp", erp),
                        (rs, n) -> rs.getString(1))
                .stream()
                .findFirst();
    }

    public List<ClienteResumo> listar() {
        return jdbc.query(
                "SELECT " + COLUNAS + " FROM cliente ORDER BY empresa, erp", Map.of(), MAPEADOR);
    }

    public Optional<ClienteResumo> buscar(long id) {
        return jdbc.query(
                        "SELECT " + COLUNAS + " FROM cliente WHERE id = :id",
                        Map.of("id", id), MAPEADOR)
                .stream()
                .findFirst();
    }

    public ClienteResumo criar(PedidoCliente pedido) {
        var params = new MapSqlParameterSource()
                .addValue("empresa", pedido.empresa().trim())
                .addValue("erp", pedido.erp().trim())
                .addValue("segredo", pedido.segredo())
                .addValue("ativo", pedido.ativo());
        try {
            return jdbc.query(
                            "INSERT INTO cliente (empresa, erp, segredo, ativo)"
                                    + " VALUES (:empresa, :erp, :segredo, :ativo)"
                                    + " RETURNING " + COLUNAS,
                            params, MAPEADOR)
                    .getFirst();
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

    /** Mostra so o comeco e o fim: o suficiente para identificar, nao para usar. */
    public static String mascarar(String segredo) {
        if (segredo == null || segredo.length() <= 4) {
            return "****";
        }
        return segredo.substring(0, 2) + "****" + segredo.substring(segredo.length() - 2);
    }
}
