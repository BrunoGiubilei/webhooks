package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Integracao do estoque com o Postgres de verdade (precisa do docker compose):
 * transacao, lock, ledger e constraints nao aparecem em teste com mock.
 *
 * <p>Cada teste cria empresa/ERP/produto/deposito com sufixo unico e limpa no
 * fim (@SpringBootTest nao e transacional: o que comita fica).
 */
@SpringBootTest
class ProcessadorEstoqueTest {

    /** Particao alta e offsets crescentes para nao colidir com mensagens reais. */
    private static final int PARTICAO = 99;
    private static final AtomicLong OFFSET = new AtomicLong(9_000_000);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ProcessadorWebhook processador;

    private String empresa;
    private String sku;
    private long empresaId;
    private long produtoId;
    private long depositoId;

    @BeforeEach
    void preparar() {
        String sufixo = UUID.randomUUID().toString().substring(0, 8);
        empresa = "TesteEstoque_" + sufixo;
        sku = "SKU-" + sufixo;
        empresaId = jdbc.queryForObject(
                "INSERT INTO empresa (nome) VALUES (?) RETURNING id", Long.class, empresa);
        depositoId = jdbc.queryForObject("""
                INSERT INTO deposito (empresa_id, codigo, nome)
                VALUES (?, '01', 'Principal') RETURNING id
                """, Long.class, empresaId);
        produtoId = jdbc.queryForObject("""
                INSERT INTO produto (empresa_id, sku, nome)
                VALUES (?, ?, 'Produto de teste') RETURNING id
                """, Long.class, empresaId, sku);
    }

    @AfterEach
    void limpar() {
        jdbc.update("DELETE FROM movimentacao_estoque WHERE produto_id = ?", produtoId);
        jdbc.update("DELETE FROM estoque WHERE produto_id = ?", produtoId);
        jdbc.update("DELETE FROM webhook WHERE empresa = ?", empresa);
        jdbc.update("DELETE FROM produto WHERE id = ?", produtoId);
        jdbc.update("DELETE FROM deposito WHERE id = ?", depositoId);
        jdbc.update("DELETE FROM empresa WHERE id = ?", empresaId);
    }

    private ResultadoWebhook processar(String body) {
        return processador.processar(empresa, "TESTE", "ESTOQUE", PARTICAO,
                OFFSET.incrementAndGet(), body);
    }

    private String corpo(String tipo, String campos) {
        return "{\"sku\":\"" + sku + "\",\"deposito\":\"01\",\"tipo\":\"" + tipo + "\"," + campos + "}";
    }

    private BigDecimal saldo() {
        return jdbc.queryForObject("""
                SELECT quantidade FROM estoque
                WHERE produto_id = ? AND deposito_id = ?
                """, BigDecimal.class, produtoId, depositoId);
    }

    private String resposta() {
        return jdbc.queryForObject(
                "SELECT response FROM webhook WHERE empresa = ? ORDER BY id DESC LIMIT 1",
                String.class, empresa);
    }

    @Test
    void entradaSomaNoSaldoEGravaLedger() {
        var resultado = processar(corpo("ENTRADA", "\"quantidade\":10,\"motivo\":\"COMPRA\""));

        assertThat(resultado).isEqualTo(ResultadoWebhook.SUCESSO);
        assertThat(saldo()).isEqualByComparingTo("10");
        var movimento = jdbc.queryForMap("""
                SELECT tipo, quantidade, saldo_anterior, saldo_novo FROM movimentacao_estoque
                WHERE produto_id = ?
                """, produtoId);
        assertThat(movimento.get("tipo")).isEqualTo("ENTRADA");
        assertThat((BigDecimal) movimento.get("quantidade")).isEqualByComparingTo("10");
        assertThat((BigDecimal) movimento.get("saldo_anterior")).isEqualByComparingTo("0");
        assertThat((BigDecimal) movimento.get("saldo_novo")).isEqualByComparingTo("10");
        assertThat(resposta()).contains("\"saldoNovo\":10");
    }

    @Test
    void saidaSubtraiDoSaldo() {
        processar(corpo("ENTRADA", "\"quantidade\":10"));
        processar(corpo("SAIDA", "\"quantidade\":4"));

        assertThat(saldo()).isEqualByComparingTo("6");
    }

    @Test
    void ajusteDefineOValorAbsoluto() {
        processar(corpo("ENTRADA", "\"quantidade\":10"));
        processar(corpo("AJUSTE", "\"estoqueNovo\":7"));

        assertThat(saldo()).isEqualByComparingTo("7");
        var ultimo = jdbc.queryForMap("""
                SELECT tipo, quantidade FROM movimentacao_estoque
                WHERE produto_id = ? ORDER BY id DESC LIMIT 1
                """, produtoId);
        assertThat(ultimo.get("tipo")).isEqualTo("AJUSTE");
        assertThat((BigDecimal) ultimo.get("quantidade")).isEqualByComparingTo("3");
    }

    @Test
    void produtoInexistente_ePayloadInvalido() {
        String body = "{\"sku\":\"NAO-EXISTE\",\"deposito\":\"01\",\"tipo\":\"ENTRADA\",\"quantidade\":1}";

        assertThatThrownBy(() -> processar(body))
                .isInstanceOf(PayloadInvalidoException.class)
                .hasMessageContaining("produto nao encontrado");
    }

    @Test
    void depositoInexistente_ePayloadInvalido() {
        String body = "{\"sku\":\"" + sku + "\",\"deposito\":\"99\",\"tipo\":\"ENTRADA\",\"quantidade\":1}";

        assertThatThrownBy(() -> processar(body))
                .isInstanceOf(PayloadInvalidoException.class)
                .hasMessageContaining("deposito 99");
    }

    @Test
    void saldoNegativo_bloqueadoQuandoAEmpresaNaoPermite() {
        assertThatThrownBy(() -> processar(corpo("SAIDA", "\"quantidade\":5")))
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessageContaining("saldo ficaria negativo");

        // rollback: nem webhook, nem estoque
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM webhook WHERE empresa = ?", Integer.class, empresa)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM estoque WHERE produto_id = ?", Integer.class, produtoId)).isZero();
    }

    @Test
    void saldoNegativo_permitidoQuandoAEmpresaConfigura() {
        jdbc.update("UPDATE empresa SET permitir_estoque_negativo = true WHERE id = ?", empresaId);

        processar(corpo("SAIDA", "\"quantidade\":5"));

        assertThat(saldo()).isEqualByComparingTo("-5");
    }

    @Test
    void reenvioComMesmoOffset_naoDuplicaMovimento() {
        long offset = OFFSET.incrementAndGet();
        String body = corpo("ENTRADA", "\"quantidade\":10");

        assertThat(processador.processar(empresa, "TESTE", "ESTOQUE", PARTICAO, offset, body))
                .isEqualTo(ResultadoWebhook.SUCESSO);
        assertThat(processador.processar(empresa, "TESTE", "ESTOQUE", PARTICAO, offset, body))
                .isEqualTo(ResultadoWebhook.REENTREGA);

        assertThat(saldo()).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM movimentacao_estoque WHERE produto_id = ?",
                Integer.class, produtoId)).isEqualTo(1);
    }

    @Test
    void duasThreadsNoMesmoProduto_saldoCorreto() throws Exception {
        var largada = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var primeiro = executor.submit(() -> {
                largada.await();
                return processar(corpo("ENTRADA", "\"quantidade\":10"));
            });
            var segundo = executor.submit(() -> {
                largada.await();
                return processar(corpo("ENTRADA", "\"quantidade\":10"));
            });
            largada.countDown();

            assertThat(primeiro.get(15, TimeUnit.SECONDS)).isEqualTo(ResultadoWebhook.SUCESSO);
            assertThat(segundo.get(15, TimeUnit.SECONDS)).isEqualTo(ResultadoWebhook.SUCESSO);
        } finally {
            executor.shutdownNow();
        }

        assertThat(saldo()).isEqualByComparingTo("20");
    }
}
