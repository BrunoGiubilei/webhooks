package dev.bruno.webhookreceiver;

/** O que o handler precisa saber do evento que já foi registrado em webhook. */
record ContextoEvento(String empresa, String erp, String evento, long webhookId) {
}
