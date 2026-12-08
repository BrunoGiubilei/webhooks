package dev.bruno.webhookreceiver.api;

/**
 * Resposta da criacao de cliente: o segredo aparece UMA vez (padrao de API
 * key). As listagens continuam mostrando so a versao mascarada.
 */
public record ClienteCriado(ClienteResumo cliente, String segredo) {
}
