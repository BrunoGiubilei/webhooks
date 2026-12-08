package dev.bruno.webhookreceiver;

/**
 * Regra de domínio violada (ex.: saldo negativo bloqueado). Mantém o retry
 * padrão antes da DLT: outra mensagem concorrente pode terminar de atualizar o
 * saldo entre as tentativas.
 */
class RegraDeNegocioException extends RuntimeException {

    RegraDeNegocioException(String mensagem) {
        super(mensagem);
    }
}
