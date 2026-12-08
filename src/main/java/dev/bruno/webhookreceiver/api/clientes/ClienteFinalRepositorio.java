package dev.bruno.webhookreceiver.api.clientes;

import dev.bruno.webhookreceiver.DocumentoFiscal;
import dev.bruno.webhookreceiver.PayloadInvalidoException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

/**
 * Cadastro do cliente final por empresa.
 *
 * <p>Dois papeis no mesmo repositorio:
 * <ul>
 *   <li>o evento VENDAS faz {@link #registrar} pelo documento (upsert); documento
 *       desconhecido nasce PROVISORIO, sem bloquear a venda;</li>
 *   <li>o console lista e promove o cadastro (PROVISORIO -> ATIVO) na pagina
 *       Clientes finais.</li>
 * </ul>
 */
@Repository
public class ClienteFinalRepositorio {

    private static final Set<String> STATUS = Set.of("PROVISORIO", "ATIVO", "INATIVO");

    private static final String CONSULTA = """
            SELECT c.id, c.empresa_id, e.nome AS empresa, c.documento, c.nome, c.status,
                   c.cliente_externo_id, c.criado_em, c.atualizado_em
            FROM cliente_final c
            JOIN empresa e ON e.id = c.empresa_id
            """;

    private static final RowMapper<ClienteFinalResumo> MAPEADOR = (rs, n) -> new ClienteFinalResumo(
            rs.getLong("id"),
            rs.getLong("empresa_id"),
            rs.getString("empresa"),
            rs.getString("documento"),
            rs.getString("nome"),
            rs.getString("status"),
            rs.getString("cliente_externo_id"),
            rs.getObject("criado_em", OffsetDateTime.class),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public ClienteFinalRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Upsert do cliente final pelo documento. Se a linha existe ATIVA/INATIVA,
     * o nome e o id externo ja cadastrados nao sao sobrescritos pelo evento;
     * se esta PROVISORIA, o ERP completa os dados.
     *
     * @return id do cliente final
     */
    public long registrar(long empresaId, String documento, String nome, String clienteExternoId) {
        String nomeFinal = nome == null || nome.isBlank() ? "Cliente " + documento : nome.trim();
        var params = new MapSqlParameterSource()
                .addValue("empresaId", empresaId)
                .addValue("documento", documento)
                .addValue("nome", nomeFinal)
                .addValue("externoId", vazioParaNulo(clienteExternoId));
        try {
            return jdbc.queryForObject("""
                    INSERT INTO cliente_final (empresa_id, documento, nome, cliente_externo_id)
                    VALUES (:empresaId, :documento, :nome, :externoId)
                    ON CONFLICT (empresa_id, documento) DO UPDATE SET
                        nome = CASE WHEN cliente_final.status = 'PROVISORIO'
                                    THEN EXCLUDED.nome ELSE cliente_final.nome END,
                        cliente_externo_id = COALESCE(
                            EXCLUDED.cliente_externo_id, cliente_final.cliente_externo_id),
                        atualizado_em = now()
                    RETURNING id
                    """, params, Long.class);
        } catch (DuplicateKeyException erro) {
            // A unique (empresa_id, cliente_externo_id) pegou: o id externo ja e de outro documento.
            throw new PayloadInvalidoException("clienteId " + clienteExternoId
                    + " ja pertence a outro cliente final da empresa");
        }
    }

    /** Resolve o cliente pelo id do ERP, se ja sincronizado e nao inativado. */
    public Optional<Long> buscarPorExterno(long empresaId, String clienteExternoId) {
        return jdbc.query("""
                SELECT id FROM cliente_final
                WHERE empresa_id = :empresaId AND cliente_externo_id = :externo
                  AND status <> 'INATIVO'
                """,
                Map.of("empresaId", empresaId, "externo", clienteExternoId),
                (rs, n) -> rs.getLong(1)).stream().findFirst();
    }

    public List<ClienteFinalResumo> listar(Long empresaId) {
        String filtro = empresaId == null ? "" : " WHERE c.empresa_id = :empresaId";
        return jdbc.query(CONSULTA + filtro + " ORDER BY e.nome, c.nome",
                new MapSqlParameterSource("empresaId", empresaId), MAPEADOR);
    }

    public Optional<ClienteFinalResumo> buscar(long id) {
        return jdbc.query(CONSULTA + " WHERE c.id = :id", Map.of("id", id), MAPEADOR)
                .stream()
                .findFirst();
    }

    public ClienteFinalResumo criar(PedidoClienteFinal pedido) {
        String documento = exigirDocumento(pedido.documento());
        String status = pedido.status() == null ? "PROVISORIO" : exigirStatus(pedido.status());
        try {
            Long id = jdbc.queryForObject("""
                    INSERT INTO cliente_final (empresa_id, documento, nome, status, cliente_externo_id)
                    VALUES (:empresaId, :documento, :nome, :status, :externoId)
                    RETURNING id
                    """,
                    new MapSqlParameterSource()
                            .addValue("empresaId", pedido.empresaId())
                            .addValue("documento", documento)
                            .addValue("nome", pedido.nome().trim())
                            .addValue("status", status)
                            .addValue("externoId", vazioParaNulo(pedido.clienteExternoId())),
                    Long.class);
            return buscar(id).orElseThrow();
        } catch (DuplicateKeyException erro) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "cliente final ja cadastrado (documento ou id externo): " + documento);
        } catch (DataIntegrityViolationException erro) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "empresa " + pedido.empresaId() + " nao encontrada");
        }
    }

    public ClienteFinalResumo atualizar(long id, AtualizacaoClienteFinal atualizacao) {
        var sets = new ArrayList<String>();
        var params = new MapSqlParameterSource("id", id);
        if (atualizacao.nome() != null && !atualizacao.nome().isBlank()) {
            sets.add("nome = :nome");
            params.addValue("nome", atualizacao.nome().trim());
        }
        if (atualizacao.status() != null) {
            sets.add("status = :status");
            params.addValue("status", exigirStatus(atualizacao.status()));
        }
        if (!sets.isEmpty()) {
            sets.add("atualizado_em = now()");
            int linhas = jdbc.update(
                    "UPDATE cliente_final SET " + String.join(", ", sets) + " WHERE id = :id", params);
            if (linhas == 0) {
                throw naoEncontrado(id);
            }
        }
        return buscar(id).orElseThrow(() -> naoEncontrado(id));
    }

    private static String exigirDocumento(String bruto) {
        String documento = DocumentoFiscal.normalizar(bruto);
        if (!DocumentoFiscal.valido(documento)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "documento invalido (CPF/CNPJ): " + bruto);
        }
        return documento;
    }

    private static String exigirStatus(String status) {
        String normalizado = status.trim().toUpperCase();
        if (!STATUS.contains(normalizado)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "status invalido: " + status + " (use PROVISORIO, ATIVO ou INATIVO)");
        }
        return normalizado;
    }

    private static String vazioParaNulo(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static ResponseStatusException naoEncontrado(long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,
                "cliente final " + id + " nao encontrado");
    }
}
