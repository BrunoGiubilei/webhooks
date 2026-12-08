package dev.bruno.webhookreceiver;

/**
 * Erro de payload ou de referência que não adianta repetir: o mesmo body vai
 * falhar de novo. O DefaultErrorHandler manda direto para a DLT, sem gastar os
 * retries, e o evento fica auditável para reprocessar depois da correção.
 */
public class PayloadInvalidoException extends RuntimeException {

    public PayloadInvalidoException(String mensagem) {
        super(mensagem);
    }
}
