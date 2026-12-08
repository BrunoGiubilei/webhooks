package dev.bruno.webhookreceiver;

/**
 * O evento ja foi aplicado antes (mesma chave de negocio, ex.: numero do
 * pedido). O ProcessadorWebhook registra status 5 e nao retenta.
 *
 * <p>Contrato do handler: lancar ANTES de qualquer escrita, para a transacao
 * seguir utilizavel e o status 5 ser gravado na mesma transacao.
 */
class EventoDuplicadoException extends RuntimeException {

    EventoDuplicadoException(String mensagem) {
        super(mensagem);
    }
}
