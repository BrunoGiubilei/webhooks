package dev.bruno.webhookreceiver;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Núcleo compartilhado dos eventos que mexem no estoque (ESTOQUE, NOTA_FISCAL,
 * VENDAS): resolve empresa/produto/depósito, trava o saldo com
 * {@code SELECT ... FOR UPDATE} e grava ledger + saldo numa transação só.
 *
 * <p>Precisa rodar dentro da transação do {@link ProcessadorWebhook}.
 */
@Component
class MovimentadorEstoque {

    /** Empresa resolvida pelo nome vindo do header/chave do evento. */
    record Empresa(long id, String nome, boolean permiteNegativo) {
    }

    record Produto(long id, String sku) {
    }

    /** Resultado de um movimento; {@code id} é nulo quando o saldo não mudou (AJUSTE no-op). */
    record Movimento(Long id, String tipo, BigDecimal quantidade,
            BigDecimal saldoAnterior, BigDecimal saldoNovo) {
    }

    private final JdbcTemplate jdbc;

    MovimentadorEstoque(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Empresa resolverEmpresa(String nome) {
        return jdbc.query(
                        "SELECT id, permitir_estoque_negativo FROM empresa WHERE nome = ?",
                        (rs, n) -> new Empresa(rs.getLong(1), nome, rs.getBoolean(2)), nome)
                .stream()
                .findFirst()
                .orElseThrow(() -> new PayloadInvalidoException(
                        "empresa nao cadastrada: " + nome + " (cadastre em Cadastros)"));
    }

    /**
     * Produto por sku e/ou codbarras. Os dois, quando vierem, precisam apontar
     * para o mesmo produto. Cadastro ausente é erro de payload (vai para a DLT
     * e volta pelo reprocessamento depois do cadastro).
     */
    Produto resolverProduto(long empresaId, String sku, String codbarras) {
        if (sku == null && codbarras == null) {
            throw new PayloadInvalidoException("sku ou codbarras obrigatorio");
        }
        Produto porSku = sku == null ? null : buscarProduto("sku", empresaId, sku).orElse(null);
        Produto porBarras = codbarras == null
                ? null : buscarProduto("codbarras", empresaId, codbarras).orElse(null);
        if (porSku != null && porBarras != null && porSku.id() != porBarras.id()) {
            throw new PayloadInvalidoException("sku " + sku + " e codbarras " + codbarras
                    + " apontam para produtos diferentes");
        }
        Produto produto = porSku != null ? porSku : porBarras;
        if (produto == null) {
            throw new PayloadInvalidoException("produto nao encontrado na empresa (sku="
                    + sku + ", codbarras=" + codbarras
                    + "): cadastre em Produtos e reprocesse pela DLT");
        }
        return produto;
    }

    /** coluna é constante interna ("sku" ou "codbarras"), nunca texto do usuário. */
    private Optional<Produto> buscarProduto(String coluna, long empresaId, String valor) {
        return jdbc.query(
                        "SELECT id, sku FROM produto WHERE empresa_id = ? AND " + coluna
                                + " = ? AND ativo",
                        (rs, n) -> new Produto(rs.getLong(1), rs.getString(2)), empresaId, valor)
                .stream()
                .findFirst();
    }

    long resolverDeposito(long empresaId, String codigo) {
        return jdbc.query(
                        "SELECT id FROM deposito WHERE empresa_id = ? AND codigo = ? AND ativo",
                        (rs, n) -> rs.getLong(1), empresaId, codigo)
                .stream()
                .findFirst()
                .orElseThrow(() -> new PayloadInvalidoException("deposito " + codigo
                        + " nao encontrado na empresa: cadastre em Cadastros"));
    }

    /**
     * Executa o movimento.
     *
     * @param valor para ENTRADA/SAIDA é o delta (&gt; 0); para AJUSTE é o saldo novo absoluto
     */
    Movimento movimentar(long webhookId, Empresa empresa, long produtoId, long depositoId,
            String tipo, BigDecimal valor, String motivo, String documento,
            OffsetDateTime ocorridoEm) {

        // Primeiro movimento cria a linha; saldo real sempre vem do SELECT abaixo.
        jdbc.update("""
                INSERT INTO estoque (produto_id, deposito_id) VALUES (?, ?)
                ON CONFLICT DO NOTHING
                """, produtoId, depositoId);
        // Lock pessimista: serializa concorrentes do mesmo produto/deposito.
        BigDecimal saldoAnterior = jdbc.queryForObject("""
                SELECT quantidade FROM estoque
                WHERE produto_id = ? AND deposito_id = ?
                FOR UPDATE
                """, BigDecimal.class, produtoId, depositoId);

        BigDecimal saldoNovo = switch (tipo) {
            case "ENTRADA" -> saldoAnterior.add(valor);
            case "SAIDA" -> saldoAnterior.subtract(valor);
            case "AJUSTE" -> valor;
            default -> throw new IllegalStateException("tipo desconhecido: " + tipo);
        };
        if (saldoNovo.signum() < 0 && !empresa.permiteNegativo()) {
            throw new RegraDeNegocioException("saldo ficaria negativo ("
                    + saldoAnterior + " -> " + saldoNovo
                    + ") e a empresa " + empresa.nome() + " nao permite estoque negativo");
        }

        BigDecimal delta = saldoNovo.subtract(saldoAnterior).abs();
        Long movimentacaoId = null;
        if (delta.signum() > 0) {
            movimentacaoId = jdbc.queryForObject("""
                    INSERT INTO movimentacao_estoque (webhook_id, produto_id, deposito_id, tipo,
                        quantidade, saldo_anterior, saldo_novo, motivo, documento, ocorrido_em)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """, Long.class,
                    webhookId, produtoId, depositoId, tipo, delta, saldoAnterior, saldoNovo,
                    motivo, documento, ocorridoEm);
            jdbc.update("""
                    UPDATE estoque SET quantidade = ?, atualizado_em = now()
                    WHERE produto_id = ? AND deposito_id = ?
                    """, saldoNovo, produtoId, depositoId);
        }
        return new Movimento(movimentacaoId, tipo, delta, saldoAnterior, saldoNovo);
    }
}
