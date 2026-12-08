package dev.bruno.webhookreceiver;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Leitura e validacao do payload JSON dos handlers (Jackson 3, modelo de arvore). */
final class PayloadJson {

    private PayloadJson() {
    }

    /** Body como objeto JSON; qualquer outra coisa vira PayloadInvalidoException. */
    static JsonNode objeto(ObjectMapper json, String body) {
        JsonNode raiz;
        try {
            raiz = json.readTree(body);
        } catch (Exception erro) {
            throw new PayloadInvalidoException("body nao e JSON valido: " + erro.getMessage());
        }
        if (raiz == null || !raiz.isObject()) {
            throw new PayloadInvalidoException("body precisa ser um objeto JSON");
        }
        return raiz;
    }

    /** Texto do campo; ausente/nulo/vazio vira null (campo opcional). */
    static String texto(JsonNode raiz, String campo) {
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

    static String textoObrigatorio(JsonNode raiz, String campo) {
        String valor = texto(raiz, campo);
        if (valor == null) {
            throw new PayloadInvalidoException(campo + " obrigatorio");
        }
        return valor;
    }

    static BigDecimal decimal(JsonNode raiz, String campo) {
        JsonNode no = raiz.path(campo);
        if (no.isMissingNode() || no.isNull()) {
            return null;
        }
        if (!no.isNumber()) {
            throw new PayloadInvalidoException(campo + " precisa ser numero");
        }
        return no.decimalValue();
    }

    static BigDecimal decimalPositivo(JsonNode raiz, String campo) {
        BigDecimal valor = decimal(raiz, campo);
        if (valor == null || valor.signum() <= 0) {
            throw new PayloadInvalidoException(campo + " precisa ser numero > 0");
        }
        return valor;
    }

    static boolean booleano(JsonNode raiz, String campo, boolean padrao) {
        JsonNode no = raiz.path(campo);
        if (no.isMissingNode() || no.isNull()) {
            return padrao;
        }
        if (!no.isBoolean()) {
            throw new PayloadInvalidoException(campo + " precisa ser true/false");
        }
        return no.booleanValue();
    }

    static OffsetDateTime dataHora(JsonNode raiz, String campo) {
        String texto = texto(raiz, campo);
        if (texto == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(texto);
        } catch (DateTimeParseException erro) {
            throw new PayloadInvalidoException(
                    campo + " invalido (ISO-8601 com fuso): " + texto);
        }
    }

    /** Array de objetos nao vazio (ex.: itens de nota fiscal/pedido). */
    static List<JsonNode> itens(JsonNode raiz, String campo) {
        JsonNode no = raiz.path(campo);
        if (!no.isArray() || no.size() == 0) {
            throw new PayloadInvalidoException(campo + " precisa ser uma lista nao vazia");
        }
        var itens = new ArrayList<JsonNode>();
        no.forEach(itens::add);
        return itens;
    }
}
