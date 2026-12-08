package dev.bruno.webhookreceiver.api.estoque;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Leitura do estoque: saldo materializado por produto/depósito e histórico do ledger. */
@Repository
public class EstoqueConsultaRepositorio {

    private static final RowMapper<SaldoEstoque> MAPEADOR_SALDO = (rs, n) -> new SaldoEstoque(
            rs.getLong("produto_id"),
            rs.getString("empresa"),
            rs.getString("sku"),
            rs.getString("produto"),
            rs.getLong("deposito_id"),
            rs.getString("deposito"),
            rs.getBigDecimal("quantidade"),
            rs.getObject("atualizado_em", OffsetDateTime.class));

    private static final RowMapper<MovimentacaoResumo> MAPEADOR_MOVIMENTO =
            (rs, n) -> new MovimentacaoResumo(
                    rs.getLong("id"),
                    rs.getLong("webhook_id"),
                    rs.getString("empresa"),
                    rs.getString("sku"),
                    rs.getString("produto"),
                    rs.getString("deposito"),
                    rs.getString("tipo"),
                    rs.getBigDecimal("quantidade"),
                    rs.getBigDecimal("saldo_anterior"),
                    rs.getBigDecimal("saldo_novo"),
                    rs.getString("motivo"),
                    rs.getString("documento"),
                    rs.getObject("ocorrido_em", OffsetDateTime.class),
                    rs.getObject("criado_em", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public EstoqueConsultaRepositorio(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<SaldoEstoque> saldos(Long empresaId, Long depositoId) {
        var condicoes = new ArrayList<String>();
        var params = new MapSqlParameterSource();
        if (empresaId != null) {
            condicoes.add("p.empresa_id = :empresaId");
            params.addValue("empresaId", empresaId);
        }
        if (depositoId != null) {
            condicoes.add("s.deposito_id = :depositoId");
            params.addValue("depositoId", depositoId);
        }
        String where = condicoes.isEmpty() ? "" : " WHERE " + String.join(" AND ", condicoes);
        return jdbc.query("""
                SELECT s.produto_id, e.nome AS empresa, p.sku, p.nome AS produto,
                       s.deposito_id, d.codigo AS deposito, s.quantidade, s.atualizado_em
                FROM estoque s
                JOIN produto p ON p.id = s.produto_id
                JOIN empresa e ON e.id = p.empresa_id
                JOIN deposito d ON d.id = s.deposito_id
                """ + where + " ORDER BY e.nome, p.sku, d.codigo", params, MAPEADOR_SALDO);
    }

    public List<MovimentacaoResumo> movimentacoes(Long empresaId, Long produtoId, int limite) {
        var condicoes = new ArrayList<String>();
        var params = new MapSqlParameterSource("limite", limite);
        if (empresaId != null) {
            condicoes.add("p.empresa_id = :empresaId");
            params.addValue("empresaId", empresaId);
        }
        if (produtoId != null) {
            condicoes.add("m.produto_id = :produtoId");
            params.addValue("produtoId", produtoId);
        }
        String where = condicoes.isEmpty() ? "" : " WHERE " + String.join(" AND ", condicoes);
        return jdbc.query("""
                SELECT m.id, m.webhook_id, e.nome AS empresa, p.sku, p.nome AS produto,
                       d.codigo AS deposito, m.tipo, m.quantidade, m.saldo_anterior, m.saldo_novo,
                       m.motivo, m.documento, m.ocorrido_em, m.criado_em
                FROM movimentacao_estoque m
                JOIN webhook w ON w.id = m.webhook_id
                JOIN produto p ON p.id = m.produto_id
                JOIN empresa e ON e.id = p.empresa_id
                JOIN deposito d ON d.id = m.deposito_id
                """ + where + " ORDER BY m.id DESC LIMIT :limite", params, MAPEADOR_MOVIMENTO);
    }
}
