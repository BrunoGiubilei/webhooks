package dev.bruno.webhookreceiver.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Leitura da tabela webhook para o console. O WHERE e montado com pedacos
 * fixos e valores por parametro nomeado (nunca concatenando entrada do usuario).
 */
@Repository
public class EventoRepositorio {

    private static final RowMapper<EventoResumo> MAPEADOR_RESUMO = (rs, n) -> new EventoResumo(
            rs.getLong("id"),
            rs.getString("empresa"),
            rs.getString("erp"),
            rs.getString("evento"),
            rs.getInt("status"),
            rs.getInt("tentativas"),
            rs.getInt("kafka_particao"),
            rs.getLong("kafka_offset"),
            rs.getObject("criado_em", OffsetDateTime.class));

    private static final RowMapper<EventoDetalhe> MAPEADOR_DETALHE = (rs, n) -> new EventoDetalhe(
            rs.getLong("id"),
            rs.getString("empresa"),
            rs.getString("erp"),
            rs.getString("evento"),
            rs.getString("hash_body"),
            rs.getString("request"),
            rs.getString("response"),
            rs.getInt("status"),
            rs.getInt("tentativas"),
            rs.getObject("agendado_para", OffsetDateTime.class),
            rs.getInt("kafka_particao"),
            rs.getLong("kafka_offset"),
            rs.getObject("criado_em", OffsetDateTime.class),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public EventoRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public RespostaEventos listar(FiltroEventos filtro) {
        var where = new StringBuilder(" WHERE true");
        var params = new MapSqlParameterSource();
        if (filtro.status() != null && !filtro.status().isEmpty()) {
            where.append(" AND status IN (:status)");
            params.addValue("status", filtro.status());
        }
        if (filtro.empresa() != null) {
            where.append(" AND empresa = :empresa");
            params.addValue("empresa", filtro.empresa());
        }
        if (filtro.erp() != null) {
            where.append(" AND erp = :erp");
            params.addValue("erp", filtro.erp());
        }
        if (filtro.evento() != null) {
            where.append(" AND evento = :evento");
            params.addValue("evento", filtro.evento());
        }
        if (filtro.texto() != null) {
            where.append(" AND (request ILIKE :texto OR response ILIKE :texto)");
            params.addValue("texto", "%" + filtro.texto() + "%");
        }

        Long total = jdbc.queryForObject("SELECT count(*) FROM webhook" + where, params, Long.class);

        params.addValue("limite", filtro.limite());
        params.addValue("offset", filtro.offset());
        List<EventoResumo> itens = jdbc.query(
                "SELECT id, empresa, erp, evento, status, tentativas, kafka_particao, kafka_offset, criado_em"
                        + " FROM webhook" + where
                        + " ORDER BY id DESC LIMIT :limite OFFSET :offset",
                params, MAPEADOR_RESUMO);

        return new RespostaEventos(itens, total == null ? 0 : total, filtro.limite(), filtro.offset());
    }

    public Optional<EventoDetalhe> detalhar(long id) {
        return jdbc.query(
                        "SELECT * FROM webhook WHERE id = :id",
                        Map.of("id", id), MAPEADOR_DETALHE)
                .stream()
                .findFirst();
    }

    public ResumoStatus resumo() {
        var porStatus = new TreeMap<Integer, Long>();
        jdbc.query(
                "SELECT status, count(*) AS total FROM webhook GROUP BY status ORDER BY status",
                (RowCallbackHandler) rs -> porStatus.put(rs.getInt("status"), rs.getLong("total")));
        long total = porStatus.values().stream().mapToLong(Long::longValue).sum();
        return new ResumoStatus(porStatus, total);
    }

    public OpcoesEventos opcoes() {
        return new OpcoesEventos(
                distintos("SELECT DISTINCT empresa FROM webhook ORDER BY empresa"),
                distintos("SELECT DISTINCT erp FROM webhook ORDER BY erp"),
                // O seletor de envio e travado no catalogo: evento inativo desaparece.
                distintos("SELECT codigo FROM evento WHERE ativo ORDER BY codigo"),
                jdbc.query(
                        """
                        SELECT e.nome AS empresa, r.codigo AS erp
                        FROM integracao i
                        JOIN empresa e ON e.id = i.empresa_id
                        JOIN erp r ON r.id = i.erp_id
                        WHERE i.ativo
                        ORDER BY e.nome, r.codigo
                        """,
                        Map.of(),
                        (rs, n) -> new OpcaoIntegracao(rs.getString("empresa"), rs.getString("erp"))));
    }

    private List<String> distintos(String sql) {
        return jdbc.query(sql, Map.of(), (rs, n) -> rs.getString(1));
    }
}
