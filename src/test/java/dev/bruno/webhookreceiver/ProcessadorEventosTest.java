package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Integracao dos eventos de negocio PRODUTOS, NOTA_FISCAL e VENDAS com o
 * Postgres de verdade (docker compose): upsert, entrada multi-item, baixa de
 * estoque, idempotencia por numero de pedido e rollback.
 */
@SpringBootTest
class ProcessadorEventosTest {

    private static final int PARTICAO = 98;
    private static final AtomicLong OFFSET = new AtomicLong(8_000_000);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ProcessadorWebhook processador;

    private String empresa;
    private String sufixo;
    private String skuA;
    private String skuB;
    private long empresaId;
    private long depositoId;
    private long produtoA;
    private long produtoB;

    @BeforeEach
    void preparar() {
        sufixo = UUID.randomUUID().toString().substring(0, 8);
        empresa = "TesteEventos_" + sufixo;
        skuA = "SKU-A-" + sufixo;
        skuB = "SKU-B-" + sufixo;
        empresaId = jdbc.queryForObject(
                "INSERT INTO empresa (nome) VALUES (?) RETURNING id", Long.class, empresa);
        depositoId = jdbc.queryForObject("""
                INSERT INTO deposito (empresa_id, codigo, nome)
                VALUES (?, '01', 'Principal') RETURNING id
                """, Long.class, empresaId);
        produtoA = criarProduto(skuA);
        produtoB = criarProduto(skuB);
    }

    private long criarProduto(String sku) {
        return jdbc.queryForObject("""
                INSERT INTO produto (empresa_id, sku, nome) VALUES (?, ?, ?) RETURNING id
                """, Long.class, empresaId, sku, "Produto " + sku);
    }

    @AfterEach
    void limpar() {
        jdbc.update("""
                DELETE FROM item_pedido
                WHERE pedido_id IN (SELECT id FROM pedido WHERE empresa_id = ?)
                """, empresaId);
        jdbc.update("DELETE FROM pedido WHERE empresa_id = ?", empresaId);
        jdbc.update("DELETE FROM cliente_final WHERE empresa_id = ?", empresaId);
        jdbc.update("""
                DELETE FROM movimentacao_estoque
                WHERE produto_id IN (SELECT id FROM produto WHERE empresa_id = ?)
                """, empresaId);
        jdbc.update("""
                DELETE FROM estoque
                WHERE produto_id IN (SELECT id FROM produto WHERE empresa_id = ?)
                """, empresaId);
        jdbc.update("DELETE FROM webhook WHERE empresa = ?", empresa);
        jdbc.update("DELETE FROM produto WHERE empresa_id = ?", empresaId);
        jdbc.update("DELETE FROM deposito WHERE empresa_id = ?", empresaId);
        jdbc.update("DELETE FROM empresa WHERE id = ?", empresaId);
    }

    private ResultadoWebhook processar(String evento, String body) {
        return processador.processar(empresa, "TESTE", evento, PARTICAO,
                OFFSET.incrementAndGet(), body);
    }

    private void entrada(String sku, int quantidade) {
        processar("ESTOQUE", "{\"sku\":\"" + sku + "\",\"deposito\":\"01\","
                + "\"tipo\":\"ENTRADA\",\"quantidade\":" + quantidade + "}");
    }

    private BigDecimal saldo(long produtoId) {
        return jdbc.queryForObject("""
                SELECT quantidade FROM estoque WHERE produto_id = ? AND deposito_id = ?
                """, BigDecimal.class, produtoId, depositoId);
    }

    private String pedido(String numero, int quantidade) {
        return "{\"numero\":\"" + numero + "\",\"cliente\":\"Fulano\",\"deposito\":\"01\","
                + "\"itens\":[{\"sku\":\"" + skuA + "\",\"quantidade\":" + quantidade + "}]}";
    }

    private String pedidoComDocumento(String numero, int quantidade, String documento) {
        return "{\"numero\":\"" + numero + "\",\"cliente\":\"Fulano\","
                + "\"clienteDocumento\":\"" + documento + "\",\"deposito\":\"01\","
                + "\"itens\":[{\"sku\":\"" + skuA + "\",\"quantidade\":" + quantidade + "}]}";
    }

    // ------------------------------------------------------------------ PRODUTOS

    @Test
    void produtos_criaEDepoisAtualizaSemDuplicar() {
        String sku = "NOVO-" + sufixo;

        processar("PRODUTOS", "{\"sku\":\"" + sku + "\",\"nome\":\"Primeiro nome\"}");
        long id = jdbc.queryForObject(
                "SELECT id FROM produto WHERE empresa_id = ? AND sku = ?", Long.class, empresaId, sku);

        processar("PRODUTOS", "{\"sku\":\"" + sku + "\",\"nome\":\"Segundo nome\",\"unidade\":\"KG\"}");

        var produto = jdbc.queryForMap(
                "SELECT id, nome, unidade FROM produto WHERE empresa_id = ? AND sku = ?", empresaId, sku);
        assertThat(produto.get("id")).isEqualTo(id);
        assertThat(produto.get("nome")).isEqualTo("Segundo nome");
        assertThat(produto.get("unidade")).isEqualTo("KG");
    }

    @Test
    void produtos_semSku_ePayloadInvalido() {
        assertThatThrownBy(() -> processar("PRODUTOS", "{\"nome\":\"Sem sku\"}"))
                .isInstanceOf(PayloadInvalidoException.class)
                .hasMessageContaining("sku");
    }

    // -------------------------------------------------------------- NOTA_FISCAL

    @Test
    void notaFiscal_daEntradaESomaItensDoMesmoProduto() {
        processar("NOTA_FISCAL", "{\"numero\":\"NF-" + sufixo + "\",\"deposito\":\"01\",\"itens\":["
                + "{\"sku\":\"" + skuA + "\",\"quantidade\":10},"
                + "{\"sku\":\"" + skuA + "\",\"quantidade\":2},"
                + "{\"sku\":\"" + skuB + "\",\"quantidade\":5}]}");

        assertThat(saldo(produtoA)).isEqualByComparingTo("12");
        assertThat(saldo(produtoB)).isEqualByComparingTo("5");
        // itens do mesmo produto foram agrupados: 2 movimentos, nao 3
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM movimentacao_estoque
                WHERE webhook_id IN (SELECT id FROM webhook WHERE empresa = ?)
                """, Integer.class, empresa)).isEqualTo(2);
    }

    @Test
    void notaFiscal_comProdutoInexistente_ePayloadInvalido() {
        assertThatThrownBy(() -> processar("NOTA_FISCAL",
                "{\"deposito\":\"01\",\"itens\":[{\"sku\":\"NAO-EXISTE\",\"quantidade\":1}]}"))
                .isInstanceOf(PayloadInvalidoException.class)
                .hasMessageContaining("produto nao encontrado");
    }

    // -------------------------------------------------------------------- VENDAS

    @Test
    void vendas_criaPedidoEBaixaEstoque() {
        entrada(skuA, 10);

        processar("VENDAS", pedido("P-" + sufixo, 4));

        assertThat(saldo(produtoA)).isEqualByComparingTo("6");
        assertThat(jdbc.queryForObject("""
                SELECT ip.quantidade FROM item_pedido ip
                JOIN pedido p ON p.id = ip.pedido_id
                WHERE p.empresa_id = ? AND p.numero = ?
                """, BigDecimal.class, empresaId, "P-" + sufixo)).isEqualByComparingTo("4");
    }

    @Test
    void vendas_reenvioDoMesmoNumero_viraStatus5SemBaixarDeNovo() {
        entrada(skuA, 10);
        processar("VENDAS", pedido("P-" + sufixo, 4));

        var segundo = processar("VENDAS", pedido("P-" + sufixo, 3));

        assertThat(segundo).isEqualTo(ResultadoWebhook.DUPLICADO);
        assertThat(saldo(produtoA)).isEqualByComparingTo("6");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pedido WHERE empresa_id = ?", Integer.class, empresaId))
                .isEqualTo(1);
    }

    @Test
    void vendas_semEstoqueSuficiente_bloqueiaERollback() {
        entrada(skuA, 3);

        assertThatThrownBy(() -> processar("VENDAS", pedido("P-" + sufixo, 5)))
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessageContaining("saldo ficaria negativo");

        assertThat(saldo(produtoA)).isEqualByComparingTo("3");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pedido WHERE empresa_id = ?
                """, Integer.class, empresaId)).isZero();
    }

    @Test
    void vendas_permiteNegativoQuandoAEmpresaConfigura() {
        jdbc.update("UPDATE empresa SET permitir_estoque_negativo = true WHERE id = ?", empresaId);

        processar("VENDAS", pedido("P-" + sufixo, 5));

        assertThat(saldo(produtoA)).isEqualByComparingTo("-5");
    }

    @Test
    void vendas_comDocumento_criaClienteFinalProvisorioEVinculaAoPedido() {
        entrada(skuA, 10);

        processar("VENDAS", pedidoComDocumento("P-" + sufixo, 2, "529.982.247-25"));

        var cliente = jdbc.queryForMap(
                "SELECT id, documento, status FROM cliente_final WHERE empresa_id = ?", empresaId);
        assertThat(cliente.get("documento")).isEqualTo("52998224725");
        assertThat(cliente.get("status")).isEqualTo("PROVISORIO");
        assertThat(jdbc.queryForObject("""
                SELECT cliente_id FROM pedido WHERE empresa_id = ? AND numero = ?
                """, Long.class, empresaId, "P-" + sufixo)).isEqualTo(cliente.get("id"));
    }

    @Test
    void vendas_mesmoDocumento_reutilizaClienteFinal() {
        entrada(skuA, 10);
        processar("VENDAS", pedidoComDocumento("P-A-" + sufixo, 2, "529.982.247-25"));
        processar("VENDAS", pedidoComDocumento("P-B-" + sufixo, 2, "52998224725"));

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM cliente_final WHERE empresa_id = ?", Integer.class, empresaId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(DISTINCT cliente_id) FROM pedido WHERE empresa_id = ?
                """, Integer.class, empresaId)).isEqualTo(1);
    }

    @Test
    void vendas_clienteIdJaCadastrado_resolveSemDocumento() {
        long clienteId = jdbc.queryForObject("""
                INSERT INTO cliente_final (empresa_id, documento, nome, status, cliente_externo_id)
                VALUES (?, '52998224725', 'Fulano', 'ATIVO', 'ERP-1') RETURNING id
                """, Long.class, empresaId);
        entrada(skuA, 10);

        processar("VENDAS", "{\"numero\":\"P-" + sufixo + "\",\"clienteId\":\"ERP-1\","
                + "\"deposito\":\"01\",\"itens\":[{\"sku\":\"" + skuA + "\",\"quantidade\":2}]}");

        assertThat(jdbc.queryForObject("""
                SELECT cliente_id FROM pedido WHERE empresa_id = ? AND numero = ?
                """, Long.class, empresaId, "P-" + sufixo)).isEqualTo(clienteId);
    }

    @Test
    void vendas_documentoInvalido_ePayloadInvalido() {
        assertThatThrownBy(() -> processar("VENDAS",
                pedidoComDocumento("P-" + sufixo, 1, "111.111.111-11")))
                .isInstanceOf(PayloadInvalidoException.class)
                .hasMessageContaining("clienteDocumento");
    }

    @Test
    void vendas_clienteIdSemCadastro_eClienteDesconhecido() {
        assertThatThrownBy(() -> processar("VENDAS",
                "{\"numero\":\"P-" + sufixo + "\",\"clienteId\":\"ERP-NAO-EXISTE\","
                        + "\"deposito\":\"01\",\"itens\":[{\"sku\":\"" + skuA + "\",\"quantidade\":1}]}"))
                .isInstanceOf(ClienteDesconhecidoException.class)
                .hasMessageContaining("clienteId");
    }
}
