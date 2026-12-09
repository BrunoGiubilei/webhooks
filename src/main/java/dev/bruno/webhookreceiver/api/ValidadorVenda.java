package dev.bruno.webhookreceiver.api;

import dev.bruno.webhookreceiver.DocumentoFiscal;
import dev.bruno.webhookreceiver.MensagemErro;
import dev.bruno.webhookreceiver.WebhookProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Validacao de contrato na borda (antes de publicar no Kafka), para o console.
 *
 * <p>O consumidor continua sendo a autoridade final: ele valida de novo e
 * resolve as referencias de banco. Aqui o objetivo e devolver 422 imediato a
 * quem enviou um payload que ja se sabe incompleto, em vez de deixar o erro
 * aparecer depois como status 4/DLT.
 */
@Component
class ValidadorVenda {

    private final ObjectMapper json;
    private final WebhookProperties props;

    ValidadorVenda(ObjectMapper json, WebhookProperties props) {
        this.json = json;
        this.props = props;
    }

    void validar(String evento, String body) {
        if (!"VENDAS".equals(evento)) {
            return;
        }
        JsonNode raiz = ler(body);
        exigirTexto(raiz, "numero");
        exigirTexto(raiz, "deposito");
        JsonNode itens = raiz.path("itens");
        if (!itens.isArray() || itens.isEmpty()) {
            throw invalido("itens precisa ser uma lista nao vazia");
        }

        String documento = texto(raiz, "clienteDocumento");
        String externo = texto(raiz, "clienteId");
        if (documento != null) {
            if (!DocumentoFiscal.valido(DocumentoFiscal.normalizar(documento))) {
                throw invalido("clienteDocumento invalido (CPF/CNPJ): " + documento);
            }
        } else if (externo != null) {
            throw invalido("clienteId exige clienteDocumento: sem documento o cliente final"
                    + " nao pode ser criado/sincronizado");
        } else if (props.vendas().exigirClienteFinal()) {
            throw invalido("modo estrito: VENDAS exige clienteDocumento");
        }
    }

    private JsonNode ler(String body) {
        JsonNode raiz;
        try {
            raiz = json.readTree(body);
        } catch (Exception erro) {
            throw invalido(MensagemErro.jsonInvalido(erro));
        }
        if (raiz == null || !raiz.isObject()) {
            throw invalido("body precisa ser um objeto JSON");
        }
        return raiz;
    }

    private static void exigirTexto(JsonNode raiz, String campo) {
        if (texto(raiz, campo) == null) {
            throw invalido(campo + " obrigatorio");
        }
    }

    private static String texto(JsonNode raiz, String campo) {
        JsonNode no = raiz.path(campo);
        if (no.isMissingNode() || no.isNull()) {
            return null;
        }
        if (!no.isString()) {
            throw invalido(campo + " precisa ser texto");
        }
        String valor = no.asString();
        return valor.isBlank() ? null : valor;
    }

    private static ResponseStatusException invalido(String mensagem) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, mensagem);
    }
}
