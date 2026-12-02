package dev.bruno.webhookreceiver;

/**
 * Resultado do processamento de uma mensagem. Vira tag da métrica de negócio
 * {@code webhook.eventos}: é o "status 4 por resultado" que só a aplicação sabe.
 */
enum ResultadoWebhook {

    SUCESSO("sucesso"),
    REENTREGA("reentrega"),
    DUPLICADO("duplicado"),
    FALHA("falha");

    private final String tag;

    ResultadoWebhook(String tag) {
        this.tag = tag;
    }

    String tag() {
        return tag;
    }
}
