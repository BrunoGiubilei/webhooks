package dev.bruno.webhookreceiver.api;

/** Onde a mensagem reprocessada foi publicada de volta no topico principal. */
public record ResultadoReprocessamento(String id, String topico, int particao, long offset) {
}
