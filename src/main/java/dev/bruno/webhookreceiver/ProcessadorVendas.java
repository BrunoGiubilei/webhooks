package dev.bruno.webhookreceiver;

import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Handler do evento VENDAS: grava o pedido + itens e baixa o estoque (SAIDA).
 *
 * <p>Idempotencia de negocio: numero de pedido unico por empresa. O reenvio com
 * body identico ja e barrado pela dedup por hash; este com body diferente vira
 * EventoDuplicado (status 5) antes de qualquer escrita.
 */
@Component
class ProcessadorVendas implements ProcessadorEvento {

    private static final String EVENTO = "VENDAS";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final MovimentadorEstoque movimentador;

    ProcessadorVendas(JdbcTemplate jdbc, ObjectMapper json, MovimentadorEstoque movimentador) {
        this.jdbc = jdbc;
        this.json = json;
        this.movimentador = movimentador;
    }

    @Override
    public String evento() {
        return EVENTO;
    }

    @Override
    public String processar(ContextoEvento contexto, String body) {
        var raiz = PayloadJson.objeto(json, body);
        String numero = PayloadJson.textoObrigatorio(raiz, "numero");
        String cliente = PayloadJson.texto(raiz, "cliente");
        String depositoCodigo = PayloadJson.textoObrigatorio(raiz, "deposito");
        var ocorridoEm = PayloadJson.dataHora(raiz, "ocorridoEm");
        var empresa = movimentador.resolverEmpresa(contexto.empresa());

        Boolean jaProcessado = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pedido WHERE empresa_id = ? AND numero = ?)
                """, Boolean.class, empresa.id(), numero);
        if (Boolean.TRUE.equals(jaProcessado)) {
            // Lancado antes de escrever: o processor grava status 5 na mesma transacao.
            // Na corrida entre duas entregas, a unique derruba uma e o retry cai aqui.
            throw new EventoDuplicadoException(
                    "pedido " + numero + " ja processado para " + empresa.nome());
        }

        long depositoId = movimentador.resolverDeposito(empresa.id(), depositoCodigo);
        var porProduto = agruparItens(empresa.id(), raiz);

        long pedidoId = jdbc.queryForObject("""
                INSERT INTO pedido (empresa_id, numero, cliente, webhook_id)
                VALUES (?, ?, ?, ?) RETURNING id
                """, Long.class, empresa.id(), numero, cliente, contexto.webhookId());

        BigDecimal total = BigDecimal.ZERO;
        for (var entrada : porProduto.entrySet()) {
            var movimento = movimentador.movimentar(contexto.webhookId(), empresa,
                    entrada.getKey(), depositoId, "SAIDA", entrada.getValue().quantidade(),
                    "VENDA", numero, ocorridoEm);
            jdbc.update("""
                    INSERT INTO item_pedido (pedido_id, produto_id, deposito_id, quantidade,
                        saldo_anterior, saldo_novo, movimentacao_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, pedidoId, entrada.getKey(), depositoId,
                    entrada.getValue().quantidade(), movimento.saldoAnterior(),
                    movimento.saldoNovo(), movimento.id());
            total = total.add(entrada.getValue().quantidade());
        }
        return resumo(new Resumo(pedidoId, numero, porProduto.size(), total));
    }

    private Map<Long, Item> agruparItens(long empresaId, JsonNode raiz) {
        var porProduto = new TreeMap<Long, Item>();
        for (var item : PayloadJson.itens(raiz, "itens")) {
            var produto = movimentador.resolverProduto(empresaId,
                    PayloadJson.texto(item, "sku"), PayloadJson.texto(item, "codbarras"));
            BigDecimal quantidade = PayloadJson.decimalPositivo(item, "quantidade");
            porProduto.merge(produto.id(), new Item(produto.sku(), quantidade),
                    (a, b) -> new Item(a.sku(), a.quantidade().add(b.quantidade())));
        }
        return porProduto;
    }

    private String resumo(Resumo resumo) {
        try {
            return json.writeValueAsString(resumo);
        } catch (Exception erro) {
            throw new IllegalStateException("nao consegui serializar o resumo da venda", erro);
        }
    }

    private record Item(String sku, BigDecimal quantidade) {
    }

    private record Resumo(long pedidoId, String numero, int itens, BigDecimal totalBaixado) {
    }
}
