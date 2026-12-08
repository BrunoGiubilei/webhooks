package dev.bruno.webhookreceiver;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Handler do evento ESTOQUE: valida o payload, resolve produto e depósito da
 * empresa, trava o saldo do par produto/depósito ({@code SELECT ... FOR UPDATE}),
 * grava o ledger e atualiza o saldo - tudo na transação do
 * {@link ProcessadorWebhook}.
 *
 * <p>O lock é o que garante saldo correto: a ordem do Kafka é por chave, e dois
 * eventos do mesmo produto podem vir de chaves (partições) diferentes.
 */
@Component
class ProcessadorEstoque implements ProcessadorEvento {

    private static final String EVENTO = "ESTOQUE";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    ProcessadorEstoque(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public String evento() {
        return EVENTO;
    }

    @Override
    public String processar(ContextoEvento contexto, String body) {
        var pedido = validar(body);
        var empresa = resolverEmpresa(contexto.empresa());
        var produto = resolverProduto(empresa.id(), pedido);
        var depositoId = resolverDeposito(empresa.id(), pedido.deposito());

        // Primeiro movimento cria a linha; saldo real sempre vem do SELECT abaixo.
        jdbc.update("""
                INSERT INTO estoque (produto_id, deposito_id) VALUES (?, ?)
                ON CONFLICT DO NOTHING
                """, produto.id(), depositoId);
        // Lock pessimista: serializa concorrentes do mesmo produto/deposito.
        BigDecimal saldoAnterior = jdbc.queryForObject("""
                SELECT quantidade FROM estoque
                WHERE produto_id = ? AND deposito_id = ?
                FOR UPDATE
                """, BigDecimal.class, produto.id(), depositoId);

        BigDecimal saldoNovo = saldoNovo(pedido, saldoAnterior);
        if (saldoNovo.signum() < 0 && !empresa.permiteNegativo()) {
            throw new RegraDeNegocioException("saldo ficaria negativo ("
                    + saldoAnterior + " -> " + saldoNovo
                    + ") e a empresa " + contexto.empresa() + " nao permite estoque negativo");
        }

        BigDecimal delta = saldoNovo.subtract(saldoAnterior).abs();
        if (delta.signum() > 0) {
            jdbc.update("""
                    INSERT INTO movimentacao_estoque (webhook_id, produto_id, deposito_id, tipo,
                        quantidade, saldo_anterior, saldo_novo, motivo, documento, ocorrido_em)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    contexto.webhookId(), produto.id(), depositoId, pedido.tipo(),
                    delta, saldoAnterior, saldoNovo, pedido.motivo(), pedido.documento(),
                    pedido.ocorridoEm());
            jdbc.update("""
                    UPDATE estoque SET quantidade = ?, atualizado_em = now()
                    WHERE produto_id = ? AND deposito_id = ?
                    """, saldoNovo, produto.id(), depositoId);
        }
        return resumo(produto.sku(), pedido.deposito(), pedido.tipo(), delta, saldoAnterior, saldoNovo);
    }

    // ---------------------------------------------------------------- validacao

    private PedidoEstoque validar(String body) {
        JsonNode raiz;
        try {
            raiz = json.readTree(body);
        } catch (Exception erro) {
            throw new PayloadInvalidoException("body nao e JSON valido: " + erro.getMessage());
        }
        if (raiz == null || !raiz.isObject()) {
            throw new PayloadInvalidoException("body precisa ser um objeto JSON");
        }

        String sku = texto(raiz, "sku");
        String codbarras = texto(raiz, "codbarras");
        if (sku == null && codbarras == null) {
            throw new PayloadInvalidoException("sku ou codbarras obrigatorio");
        }
        String deposito = texto(raiz, "deposito");
        if (deposito == null) {
            throw new PayloadInvalidoException("deposito obrigatorio (codigo, ex.: \"01\")");
        }
        String tipo = texto(raiz, "tipo");
        if (!"ENTRADA".equals(tipo) && !"SAIDA".equals(tipo) && !"AJUSTE".equals(tipo)) {
            throw new PayloadInvalidoException("tipo deve ser ENTRADA, SAIDA ou AJUSTE");
        }
        BigDecimal quantidade = decimal(raiz, "quantidade");
        BigDecimal estoqueNovo = decimal(raiz, "estoqueNovo");
        if ("AJUSTE".equals(tipo)) {
            if (estoqueNovo == null || estoqueNovo.signum() < 0) {
                throw new PayloadInvalidoException("AJUSTE exige estoqueNovo >= 0");
            }
            if (quantidade != null) {
                throw new PayloadInvalidoException("AJUSTE nao aceita quantidade (use estoqueNovo)");
            }
        } else {
            if (quantidade == null || quantidade.signum() <= 0) {
                throw new PayloadInvalidoException(tipo + " exige quantidade > 0");
            }
            if (estoqueNovo != null) {
                throw new PayloadInvalidoException(tipo + " nao aceita estoqueNovo (use quantidade)");
            }
        }
        String ocorridoEmTexto = texto(raiz, "ocorridoEm");
        OffsetDateTime ocorridoEm = null;
        if (ocorridoEmTexto != null) {
            try {
                ocorridoEm = OffsetDateTime.parse(ocorridoEmTexto);
            } catch (DateTimeParseException erro) {
                throw new PayloadInvalidoException(
                        "ocorridoEm invalido (ISO-8601 com fuso): " + ocorridoEmTexto);
            }
        }
        return new PedidoEstoque(sku, codbarras, deposito, tipo, quantidade, estoqueNovo,
                texto(raiz, "motivo"), texto(raiz, "documento"), ocorridoEm);
    }

    private static String texto(JsonNode raiz, String campo) {
        JsonNode no = raiz.path(campo);
        if (no.isMissingNode() || no.isNull()) {
            return null;
        }
        if (!no.isString()) {
            throw new PayloadInvalidoException(campo + " precisa ser texto");
        }
        String valor = no.asString();
        return valor.isBlank() ? null : valor;
    }

    private static BigDecimal decimal(JsonNode raiz, String campo) {
        JsonNode no = raiz.path(campo);
        if (no.isMissingNode() || no.isNull()) {
            return null;
        }
        if (!no.isNumber()) {
            throw new PayloadInvalidoException(campo + " precisa ser numero");
        }
        return no.decimalValue();
    }

    // --------------------------------------------------------------- resolucao

    private record Empresa(long id, boolean permiteNegativo) {
    }

    private Empresa resolverEmpresa(String nome) {
        return jdbc.query(
                        "SELECT id, permitir_estoque_negativo FROM empresa WHERE nome = ?",
                        (rs, n) -> new Empresa(rs.getLong(1), rs.getBoolean(2)), nome)
                .stream()
                .findFirst()
                .orElseThrow(() -> new PayloadInvalidoException(
                        "empresa nao cadastrada: " + nome + " (cadastre em Cadastros)"));
    }

    private record Produto(long id, String sku) {
    }

    private Produto resolverProduto(long empresaId, PedidoEstoque pedido) {
        Produto porSku = pedido.sku() == null ? null
                : buscarProduto("sku", empresaId, pedido.sku()).orElse(null);
        Produto porBarras = pedido.codbarras() == null ? null
                : buscarProduto("codbarras", empresaId, pedido.codbarras()).orElse(null);
        if (porSku != null && porBarras != null && porSku.id() != porBarras.id()) {
            throw new PayloadInvalidoException("sku " + pedido.sku() + " e codbarras "
                    + pedido.codbarras() + " apontam para produtos diferentes");
        }
        Produto produto = porSku != null ? porSku : porBarras;
        if (produto == null) {
            throw new PayloadInvalidoException("produto nao encontrado na empresa (sku="
                    + pedido.sku() + ", codbarras=" + pedido.codbarras()
                    + "): cadastre em Produtos e reprocesse pela DLT");
        }
        return produto;
    }

    /** coluna é constante interna ("sku" ou "codbarras"), nunca texto do usuario. */
    private Optional<Produto> buscarProduto(String coluna, long empresaId, String valor) {
        return jdbc.query(
                        "SELECT id, sku FROM produto WHERE empresa_id = ? AND " + coluna
                                + " = ? AND ativo",
                        (rs, n) -> new Produto(rs.getLong(1), rs.getString(2)), empresaId, valor)
                .stream()
                .findFirst();
    }

    private long resolverDeposito(long empresaId, String codigo) {
        return jdbc.query(
                        "SELECT id FROM deposito WHERE empresa_id = ? AND codigo = ? AND ativo",
                        (rs, n) -> rs.getLong(1), empresaId, codigo)
                .stream()
                .findFirst()
                .orElseThrow(() -> new PayloadInvalidoException("deposito " + codigo
                        + " nao encontrado na empresa: cadastre em Cadastros"));
    }

    // ------------------------------------------------------------------ calculo

    private static BigDecimal saldoNovo(PedidoEstoque pedido, BigDecimal saldoAnterior) {
        return switch (pedido.tipo()) {
            case "ENTRADA" -> saldoAnterior.add(pedido.quantidade());
            case "SAIDA" -> saldoAnterior.subtract(pedido.quantidade());
            case "AJUSTE" -> pedido.estoqueNovo();
            default -> throw new IllegalStateException("tipo validado antes: " + pedido.tipo());
        };
    }

    private String resumo(String sku, String deposito, String tipo, BigDecimal delta,
            BigDecimal saldoAnterior, BigDecimal saldoNovo) {
        try {
            return json.writeValueAsString(new Resumo(
                    sku, deposito, tipo, delta, saldoAnterior, saldoNovo));
        } catch (Exception erro) {
            throw new IllegalStateException("nao consegui serializar o resumo do estoque", erro);
        }
    }

    private record Resumo(String sku, String deposito, String tipo, BigDecimal quantidade,
            BigDecimal saldoAnterior, BigDecimal saldoNovo) {
    }

    private record PedidoEstoque(String sku, String codbarras, String deposito, String tipo,
            BigDecimal quantidade, BigDecimal estoqueNovo, String motivo, String documento,
            OffsetDateTime ocorridoEm) {
    }
}
