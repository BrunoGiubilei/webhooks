package dev.bruno.webhookreceiver.api.cadastros;

import java.time.OffsetDateTime;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * CRUD dos cadastros do modelo ERP. A regra de quem pode escrever fica no
 * SegurancaConfig (escrita so ADMIN); aqui o banco garante a unicidade.
 */
@Repository
public class CadastrosRepositorio {

    private static final String COLUNAS_EMPRESA =
            "id, nome, cnpj, permitir_estoque_negativo, ativo, criado_em, atualizado_em";

    private static final RowMapper<EmpresaResumo> MAPEADOR_EMPRESA = (rs, n) -> new EmpresaResumo(
            rs.getLong("id"),
            rs.getString("nome"),
            rs.getString("cnpj"),
            rs.getBoolean("permitir_estoque_negativo"),
            rs.getBoolean("ativo"),
            rs.getObject("criado_em", OffsetDateTime.class),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private static final RowMapper<ErpResumo> MAPEADOR_ERP = (rs, n) -> new ErpResumo(
            rs.getLong("id"),
            rs.getString("codigo"),
            rs.getString("nome"),
            rs.getBoolean("ativo"),
            rs.getObject("criado_em", OffsetDateTime.class));

    private static final RowMapper<EventoCatalogoResumo> MAPEADOR_EVENTO =
            (rs, n) -> new EventoCatalogoResumo(
                    rs.getLong("id"),
                    rs.getString("codigo"),
                    rs.getString("nome"),
                    rs.getString("descricao"),
                    rs.getBoolean("ativo"),
                    rs.getObject("criado_em", OffsetDateTime.class));

    private static final RowMapper<DepositoResumo> MAPEADOR_DEPOSITO = (rs, n) -> new DepositoResumo(
            rs.getLong("id"),
            rs.getLong("empresa_id"),
            rs.getString("empresa"),
            rs.getString("codigo"),
            rs.getString("nome"),
            rs.getBoolean("ativo"),
            rs.getObject("criado_em", OffsetDateTime.class));

    private static final String CONSULTA_DEPOSITO = """
            SELECT d.id, d.empresa_id, e.nome AS empresa, d.codigo, d.nome, d.ativo, d.criado_em
            FROM deposito d
            JOIN empresa e ON e.id = d.empresa_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public CadastrosRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ empresa

    public List<EmpresaResumo> listarEmpresas() {
        return jdbc.query(
                "SELECT " + COLUNAS_EMPRESA + " FROM empresa ORDER BY nome", Map.of(), MAPEADOR_EMPRESA);
    }

    public Optional<EmpresaResumo> buscarEmpresa(long id) {
        return jdbc.query(
                        "SELECT " + COLUNAS_EMPRESA + " FROM empresa WHERE id = :id",
                        Map.of("id", id), MAPEADOR_EMPRESA)
                .stream()
                .findFirst();
    }

    /**
     * Empresa e deposito principal na MESMA transacao: nao existe empresa sem
     * deposito para receber estoque. Se o deposito falhar, a empresa some junto.
     */
    @Transactional
    public EmpresaResumo criarEmpresa(PedidoEmpresa pedido) {
        var params = parametrosEmpresa(pedido);
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO empresa (nome, cnpj, permitir_estoque_negativo, ativo)
                    VALUES (:nome, :cnpj, :permitirNegativo, :ativo)
                    RETURNING id
                    """,
                    params, Long.class);
            jdbc.update(
                    """
                    INSERT INTO deposito (empresa_id, codigo, nome)
                    VALUES (:empresaId, '01', 'Principal')
                    """,
                    Map.of("empresaId", id));
            return buscarEmpresa(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "empresa ja cadastrada: " + pedido.nome());
        }
    }

    public EmpresaResumo atualizarEmpresa(long id, PedidoEmpresa pedido) {
        var params = parametrosEmpresa(pedido).addValue("id", id);
        try {
            int linhas = jdbc.update(
                    """
                    UPDATE empresa
                    SET nome = :nome, cnpj = :cnpj, permitir_estoque_negativo = :permitirNegativo,
                        ativo = :ativo, atualizado_em = now()
                    WHERE id = :id
                    """,
                    params);
            exigirLinha(linhas, "empresa", id);
            return buscarEmpresa(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "empresa ja cadastrada: " + pedido.nome());
        }
    }

    private MapSqlParameterSource parametrosEmpresa(PedidoEmpresa pedido) {
        return new MapSqlParameterSource()
                .addValue("nome", pedido.nome().trim())
                .addValue("cnpj", vazioParaNulo(pedido.cnpj()))
                .addValue("permitirNegativo", pedido.permitirEstoqueNegativo())
                .addValue("ativo", pedido.ativo());
    }

    // ---------------------------------------------------------------------- erp

    public List<ErpResumo> listarErps() {
        return jdbc.query(
                "SELECT id, codigo, nome, ativo, criado_em FROM erp ORDER BY codigo",
                Map.of(), MAPEADOR_ERP);
    }

    public Optional<ErpResumo> buscarErp(long id) {
        return jdbc.query(
                        "SELECT id, codigo, nome, ativo, criado_em FROM erp WHERE id = :id",
                        Map.of("id", id), MAPEADOR_ERP)
                .stream()
                .findFirst();
    }

    public ErpResumo criarErp(PedidoErp pedido) {
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO erp (codigo, nome, ativo)
                    VALUES (:codigo, :nome, :ativo)
                    RETURNING id
                    """,
                    parametrosErp(pedido), Long.class);
            return buscarErp(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "ERP ja cadastrado: " + pedido.codigo());
        }
    }

    public ErpResumo atualizarErp(long id, PedidoErp pedido) {
        try {
            int linhas = jdbc.update(
                    "UPDATE erp SET codigo = :codigo, nome = :nome, ativo = :ativo WHERE id = :id",
                    parametrosErp(pedido).addValue("id", id));
            exigirLinha(linhas, "ERP", id);
            return buscarErp(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "ERP ja cadastrado: " + pedido.codigo());
        }
    }

    private MapSqlParameterSource parametrosErp(PedidoErp pedido) {
        return new MapSqlParameterSource()
                .addValue("codigo", pedido.codigo().trim())
                .addValue("nome", pedido.nome().trim())
                .addValue("ativo", pedido.ativo());
    }

    // ------------------------------------------------------------------- evento

    public List<EventoCatalogoResumo> listarEventos() {
        return jdbc.query(
                "SELECT id, codigo, nome, descricao, ativo, criado_em FROM evento ORDER BY codigo",
                Map.of(), MAPEADOR_EVENTO);
    }

    public Optional<EventoCatalogoResumo> buscarEvento(long id) {
        return jdbc.query(
                        "SELECT id, codigo, nome, descricao, ativo, criado_em FROM evento WHERE id = :id",
                        Map.of("id", id), MAPEADOR_EVENTO)
                .stream()
                .findFirst();
    }

    public EventoCatalogoResumo criarEvento(PedidoEventoCatalogo pedido) {
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO evento (codigo, nome, descricao, ativo)
                    VALUES (:codigo, :nome, :descricao, :ativo)
                    RETURNING id
                    """,
                    parametrosEvento(pedido), Long.class);
            return buscarEvento(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "evento ja cadastrado: " + pedido.codigo());
        }
    }

    public EventoCatalogoResumo atualizarEvento(long id, PedidoEventoCatalogo pedido) {
        try {
            int linhas = jdbc.update(
                    """
                    UPDATE evento SET codigo = :codigo, nome = :nome,
                        descricao = :descricao, ativo = :ativo
                    WHERE id = :id
                    """,
                    parametrosEvento(pedido).addValue("id", id));
            exigirLinha(linhas, "evento", id);
            return buscarEvento(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "evento ja cadastrado: " + pedido.codigo());
        }
    }

    private MapSqlParameterSource parametrosEvento(PedidoEventoCatalogo pedido) {
        return new MapSqlParameterSource()
                .addValue("codigo", pedido.codigo().trim())
                .addValue("nome", pedido.nome().trim())
                .addValue("descricao", vazioParaNulo(pedido.descricao()))
                .addValue("ativo", pedido.ativo());
    }

    // ------------------------------------------------------------------ deposito

    public List<DepositoResumo> listarDepositos() {
        return jdbc.query(CONSULTA_DEPOSITO + " ORDER BY e.nome, d.codigo", Map.of(), MAPEADOR_DEPOSITO);
    }

    public Optional<DepositoResumo> buscarDeposito(long id) {
        return jdbc.query(CONSULTA_DEPOSITO + " WHERE d.id = :id", Map.of("id", id), MAPEADOR_DEPOSITO)
                .stream()
                .findFirst();
    }

    public DepositoResumo criarDeposito(PedidoDeposito pedido) {
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO deposito (empresa_id, codigo, nome, ativo)
                    VALUES (:empresaId, :codigo, :nome, :ativo)
                    RETURNING id
                    """,
                    parametrosDeposito(pedido), Long.class);
            return buscarDeposito(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "deposito ja cadastrado para a empresa: " + pedido.codigo());
        } catch (DataIntegrityViolationException erro) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "empresa " + pedido.empresaId() + " nao encontrada");
        }
    }

    public DepositoResumo atualizarDeposito(long id, AtualizacaoDeposito atualizacao) {
        try {
            int linhas = jdbc.update(
                    """
                    UPDATE deposito SET codigo = :codigo, nome = :nome, ativo = :ativo
                    WHERE id = :id
                    """,
                    new MapSqlParameterSource()
                            .addValue("codigo", atualizacao.codigo().trim())
                            .addValue("nome", atualizacao.nome().trim())
                            .addValue("ativo", atualizacao.ativo() == null ? true : atualizacao.ativo())
                            .addValue("id", id));
            exigirLinha(linhas, "deposito", id);
            return buscarDeposito(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "deposito ja cadastrado para a empresa: " + atualizacao.codigo());
        }
    }

    private MapSqlParameterSource parametrosDeposito(PedidoDeposito pedido) {
        return new MapSqlParameterSource()
                .addValue("empresaId", pedido.empresaId())
                .addValue("codigo", pedido.codigo().trim())
                .addValue("nome", pedido.nome().trim())
                .addValue("ativo", pedido.ativo());
    }

    // ------------------------------------------------------------------- comum

    private static void exigirLinha(int linhas, String recurso, long id) {
        if (linhas == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    recurso + " " + id + " nao encontrado");
        }
    }

    private static String vazioParaNulo(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }
}
