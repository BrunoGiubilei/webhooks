package dev.bruno.webhookreceiver;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Handler do evento ESTOQUE: valida o payload e delega o movimento ao
 * {@link MovimentadorEstoque} (lock, ledger e saldo na transação do
 * {@link ProcessadorWebhook}).
 */
@Component
class ProcessadorEstoque implements ProcessadorEvento {

    private static final String EVENTO = "ESTOQUE";

    private final MovimentadorEstoque movimentador;
    private final ObjectMapper json;

    ProcessadorEstoque(MovimentadorEstoque movimentador, ObjectMapper json) {
        this.movimentador = movimentador;
        this.json = json;
    }

    @Override
    public String evento() {
        return EVENTO;
    }

    @Override
    public String processar(ContextoEvento contexto, String body) {
        var pedido = validar(PayloadJson.objeto(json, body));
        var empresa = movimentador.resolverEmpresa(contexto.empresa());
        var produto = movimentador.resolverProduto(empresa.id(), pedido.sku(), pedido.codbarras());
        long depositoId = movimentador.resolverDeposito(empresa.id(), pedido.deposito());

        var movimento = movimentador.movimentar(contexto.webhookId(), empresa, produto.id(),
                depositoId, pedido.tipo(),
                "AJUSTE".equals(pedido.tipo()) ? pedido.estoqueNovo() : pedido.quantidade(),
                pedido.motivo(), pedido.documento(), pedido.ocorridoEm());

        return resumo(produto.sku(), pedido.deposito(), movimento);
    }

    private PedidoEstoque validar(JsonNode raiz) {
        String sku = PayloadJson.texto(raiz, "sku");
        String codbarras = PayloadJson.texto(raiz, "codbarras");
        if (sku == null && codbarras == null) {
            throw new PayloadInvalidoException("sku ou codbarras obrigatorio");
        }
        String deposito = PayloadJson.texto(raiz, "deposito");
        if (deposito == null) {
            throw new PayloadInvalidoException("deposito obrigatorio (codigo, ex.: \"01\")");
        }
        String tipo = PayloadJson.texto(raiz, "tipo");
        if (!"ENTRADA".equals(tipo) && !"SAIDA".equals(tipo) && !"AJUSTE".equals(tipo)) {
            throw new PayloadInvalidoException("tipo deve ser ENTRADA, SAIDA ou AJUSTE");
        }
        BigDecimal quantidade = PayloadJson.decimal(raiz, "quantidade");
        BigDecimal estoqueNovo = PayloadJson.decimal(raiz, "estoqueNovo");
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
        return new PedidoEstoque(sku, codbarras, deposito, tipo, quantidade, estoqueNovo,
                PayloadJson.texto(raiz, "motivo"), PayloadJson.texto(raiz, "documento"),
                PayloadJson.dataHora(raiz, "ocorridoEm"));
    }

    private String resumo(String sku, String deposito, MovimentadorEstoque.Movimento movimento) {
        try {
            return json.writeValueAsString(new Resumo(sku, deposito, movimento.tipo(),
                    movimento.quantidade(), movimento.saldoAnterior(), movimento.saldoNovo()));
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
