package dev.bruno.webhookreceiver.api;

import java.util.List;

/** Pagina de eventos: itens + total que casa com o filtro (para o "N de M"). */
public record RespostaEventos(List<EventoResumo> itens, long total, int limite, int offset) {
}
