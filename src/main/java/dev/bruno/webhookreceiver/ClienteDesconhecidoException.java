package dev.bruno.webhookreceiver;

/**
 * Venda que nao consegue identificar o cliente final no modo estrito (sem
 * documento e sem cliente externo cadastrado).
 *
 * <p>Nao adianta repetir o mesmo body: o {@code DefaultErrorHandler} manda
 * direto para a DLT, sem gastar retries, e o evento fica auditavel para
 * reprocessar depois que o cliente for sincronizado.
 */
public class ClienteDesconhecidoException extends RuntimeException {

    public ClienteDesconhecidoException(String mensagem) {
        super(mensagem);
    }
}
