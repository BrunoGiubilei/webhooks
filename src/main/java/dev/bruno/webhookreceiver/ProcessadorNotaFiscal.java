package dev.bruno.webhookreceiver;

import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Handler do evento NOTA_FISCAL: entrada de estoque dos itens da nota.
 *
 * <p>Itens do mesmo produto sao somados antes (o ledger tem unique por
 * webhook+produto+deposito) e a ordem do TreeMap e a de produto_id: travar
 * sempre na mesma ordem evita deadlock entre duas notas concorrentes.
 */
@Component
class ProcessadorNotaFiscal implements ProcessadorEvento {

    private static final String EVENTO = "NOTA_FISCAL";

    private final MovimentadorEstoque movimentador;
    private final ObjectMapper json;

    ProcessadorNotaFiscal(MovimentadorEstoque movimentador, ObjectMapper json) {
        this.movimentador = movimentador;
        this.json = json;
    }

    @Override
    public String evento() {
        return EVENTO;
    }

    @Override
    public String processar(ContextoEvento contexto, String body) {
        var raiz = PayloadJson.objeto(json, body);
        String numero = PayloadJson.texto(raiz, "numero");
        String depositoCodigo = PayloadJson.textoObrigatorio(raiz, "deposito");
        String motivo = PayloadJson.texto(raiz, "motivo");
        var ocorridoEm = PayloadJson.dataHora(raiz, "ocorridoEm");
        var empresa = movimentador.resolverEmpresa(contexto.empresa());
        long depositoId = movimentador.resolverDeposito(empresa.id(), depositoCodigo);

        var porProduto = agruparItens(empresa.id(), raiz);
        BigDecimal total = BigDecimal.ZERO;
        for (var entrada : porProduto.entrySet()) {
            var movimento = movimentador.movimentar(contexto.webhookId(), empresa,
                    entrada.getKey(), depositoId, "ENTRADA", entrada.getValue().quantidade(),
                    motivo == null ? "NOTA_FISCAL" : motivo, numero, ocorridoEm);
            total = total.add(movimento.quantidade());
        }
        return resumo(new Resumo(numero, porProduto.size(), total));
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
            throw new IllegalStateException("nao consegui serializar o resumo da nota", erro);
        }
    }

    private record Item(String sku, BigDecimal quantidade) {
    }

    private record Resumo(String numero, int itens, BigDecimal totalEntrada) {
    }
}
