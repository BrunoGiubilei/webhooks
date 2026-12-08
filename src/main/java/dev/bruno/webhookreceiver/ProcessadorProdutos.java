package dev.bruno.webhookreceiver;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Handler do evento PRODUTOS: o ERP cadastra/atualiza o produto.
 * Upsert por (empresa, sku): o mesmo evento pode vir varias vezes sem duplicar.
 *
 * <p>Semantica de estado completo: o body substitui os campos do produto
 * (omitir codbarras limpa o codigo; omitir ativo assume true), como um
 * cadastro vindo do ERP.
 */
@Component
class ProcessadorProdutos implements ProcessadorEvento {

    private static final String EVENTO = "PRODUTOS";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final MovimentadorEstoque movimentador;

    ProcessadorProdutos(JdbcTemplate jdbc, ObjectMapper json, MovimentadorEstoque movimentador) {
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
        String sku = PayloadJson.textoObrigatorio(raiz, "sku");
        String nome = PayloadJson.textoObrigatorio(raiz, "nome");
        String codbarras = PayloadJson.texto(raiz, "codbarras");
        String unidade = PayloadJson.texto(raiz, "unidade");
        boolean ativo = PayloadJson.booleano(raiz, "ativo", true);
        var empresa = movimentador.resolverEmpresa(contexto.empresa());

        long produtoId;
        try {
            produtoId = jdbc.queryForObject("""
                    INSERT INTO produto (empresa_id, sku, codbarras, nome, unidade, ativo)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (empresa_id, sku) DO UPDATE
                       SET codbarras = EXCLUDED.codbarras,
                           nome = EXCLUDED.nome,
                           unidade = EXCLUDED.unidade,
                           ativo = EXCLUDED.ativo,
                           atualizado_em = now()
                    RETURNING id
                    """, Long.class, empresa.id(), sku, codbarras, nome,
                    unidade == null ? "UN" : unidade, ativo);
        } catch (DuplicateKeyException erro) {
            // unique parcial (empresa_id, codbarras): outro SKU ja usa este codigo
            throw new PayloadInvalidoException("codbarras " + codbarras
                    + " ja pertence a outro produto da empresa");
        }
        return resumo(new Resumo(produtoId, sku, ativo));
    }

    private String resumo(Resumo resumo) {
        try {
            return json.writeValueAsString(resumo);
        } catch (Exception erro) {
            throw new IllegalStateException("nao consegui serializar o resumo de produto", erro);
        }
    }

    private record Resumo(long produtoId, String sku, boolean ativo) {
    }
}
