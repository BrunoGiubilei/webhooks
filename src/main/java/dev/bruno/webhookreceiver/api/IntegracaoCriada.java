package dev.bruno.webhookreceiver.api;

/**
 * Resposta da criacao de integracao: o segredo aparece UMA vez (padrao de API
 * key). As listagens continuam mostrando so a versao mascarada.
 */
public record IntegracaoCriada(IntegracaoResumo integracao, String segredo) {
}
