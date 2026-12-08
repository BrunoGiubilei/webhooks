package dev.bruno.webhookreceiver.api;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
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
 * <p>Desde a V2, cliente referencia os cadastros empresa/erp por FK: criar um
 * cliente exige que empresa e ERP existam (tela de Cadastros). O console
 * continua vendo os nomes pelo join.
 */
@Repository
public class ClienteRepositorio {

    private static final SecureRandom ALEATORIO = new SecureRandom();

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

    public ClienteCriado criar(PedidoCliente pedido) {
        long empresaId = exigirEmpresa(pedido.empresa().trim());
        long erpId = exigirErp(pedido.erp().trim());
        // Sem segredo no pedido, a API gera: o usuario recebe uma vez e nao
        // precisa inventar/colar um valor (padrao de API key).
        String segredo = pedido.segredo() == null ? gerarSegredo() : pedido.segredo();
        var params = new MapSqlParameterSource()
                .addValue("empresaId", empresaId)
                .addValue("erpId", erpId)
                .addValue("segredo", segredo)
                .addValue("ativo", pedido.ativo());
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO cliente (empresa_id, erp_id, segredo, ativo)
                    VALUES (:empresaId, :erpId, :segredo, :ativo)
                    RETURNING id
                    """,
                    params, Long.class);
            return new ClienteCriado(buscar(id).orElseThrow(), segredo);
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
     * Cadastro obrigatorio desde a fase 3: a tela de Clientes usa os seletores
     * de Cadastros, entao criar empresa/ERP sob demanda esconderia o fluxo.
     */
    private long exigirEmpresa(String nome) {
        return jdbc.query(
                        "SELECT id FROM empresa WHERE nome = :nome",
                        Map.of("nome", nome), (rs, n) -> rs.getLong(1))
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "empresa nao cadastrada: " + nome + " (cadastre em Cadastros)"));
    }

    private long exigirErp(String codigo) {
        return jdbc.query(
                        "SELECT id FROM erp WHERE codigo = :codigo",
                        Map.of("codigo", codigo), (rs, n) -> rs.getLong(1))
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "ERP nao cadastrado: " + codigo + " (cadastre em Cadastros)"));
    }

    /** 32 bytes em hex. O HMAC precisa do valor original, entao nao e hash: um cofre guardaria. */
    public static String gerarSegredo() {
        byte[] bytes = new byte[32];
        ALEATORIO.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** Mostra so o comeco e o fim: o suficiente para identificar, nao para usar. */
    public static String mascarar(String segredo) {
        if (segredo == null || segredo.length() <= 4) {
            return "****";
        }
        return segredo.substring(0, 2) + "****" + segredo.substring(segredo.length() - 2);
    }
}
