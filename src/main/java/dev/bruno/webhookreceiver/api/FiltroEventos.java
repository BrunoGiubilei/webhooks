package dev.bruno.webhookreceiver.api;

import java.util.List;

/**
 * Filtro ja normalizado pelo controller (texto vazio virou null, limites
 * validados). Valores nunca entram no SQL por concatenacao: o repositorio usa
 * parametros nomeados.
 */
public record FiltroEventos(
        List<Integer> status,
        String empresa,
        String erp,
        String evento,
        String texto,
        int limite,
        int offset) {
}
