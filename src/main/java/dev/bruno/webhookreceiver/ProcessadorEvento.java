package dev.bruno.webhookreceiver;

/**
 * Efeito de domínio de um evento do catálogo.
 *
 * <p>Roda DENTRO da transação do {@link ProcessadorWebhook}: se lançar exceção,
 * o registro do webhook some junto (rollback) e o Kafka reentrega. Implementado
 * por um bean por evento; o {@link DespachanteEventos} escolhe pelo código.
 */
interface ProcessadorEvento {

    /** Código do catálogo que este handler atende (ex.: ESTOQUE). */
    String evento();

    /**
     * Executa o efeito de domínio do evento.
     *
     * @param contexto empresa/ERP/evento já identificados e o id da linha em webhook
     * @param body     payload cru que chegou
     * @return resumo (texto) para gravar em {@code webhook.response}
     */
    String processar(ContextoEvento contexto, String body);
}
