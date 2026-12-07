package dev.bruno.webhookreceiver.api;

import java.util.List;

/** Valores distintos para popular os filtros do console. */
public record OpcoesEventos(List<String> empresas, List<String> erps, List<String> eventos) {
}
