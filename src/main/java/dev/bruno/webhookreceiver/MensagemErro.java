package dev.bruno.webhookreceiver;

import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.core.JacksonException;

/**
 * Traduz excecoes em texto curto e humano para o console e para a coluna
 * {@code webhook.response}.
 *
 * <p>Regra: quem opera o sistema ve o que aconteceu e o que fazer; nome de
 * classe Java, SQL e stack trace ficam no log da aplicacao. Antes, o response
 * de um evento com status 4 guardava a excecao crua (ex.:
 * {@code ListenerExecutionFailedException: Listener failed; nested exception is...}).
 */
public final class MensagemErro {

    private MensagemErro() {
    }

    /** Erro de JSON na borda ou no consumidor, com a posicao quando o parser informa. */
    public static String jsonInvalido(Throwable erro) {
        if (erro instanceof JacksonException jackson && jackson.getLocation() != null) {
            var local = jackson.getLocation();
            return "body nao e JSON valido (linha " + local.getLineNr()
                    + ", coluna " + local.getColumnNr() + ")";
        }
        return "body nao e JSON valido";
    }

    /**
     * Texto gravado em {@code webhook.response} quando as tentativas acabam
     * (status 4). Categoria conhecida vem da regra de dominio; o resto vira
     * ERRO_INTERNO sem detalhe (o log guarda a excecao completa).
     */
    static String descrever(Throwable erro) {
        return switch (causaConhecida(erro)) {
            case PayloadInvalidoException e -> "PAYLOAD_INVALIDO: " + texto(e);
            case ClienteDesconhecidoException e -> "CLIENTE_DESCONHECIDO: " + texto(e);
            case RegraDeNegocioException e -> "REGRA_DE_NEGOCIO: " + texto(e);
            case EventoDuplicadoException e -> "DUPLICADO: " + texto(e);
            case DataIntegrityViolationException e ->
                    "CONFLITO_DE_DADOS: registro duplicado ou referencia inexistente (detalhe no log)";
            case IllegalStateException e when "falha simulada".equals(e.getMessage()) ->
                    "FALHA_SIMULADA: evento de teste marcado com \"falhar\":true";
            default -> "ERRO_INTERNO: falha inesperada ao processar o evento (detalhe no log)";
        };
    }

    /**
     * Desce a cadeia de causas: o Spring Kafka embrulha a excecao real em
     * {@code ListenerExecutionFailedException}. Sem isso a classificacao veria
     * sempre o embrulho e cairia em ERRO_INTERNO.
     */
    private static Throwable causaConhecida(Throwable erro) {
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            if (ehConhecida(atual)) {
                return atual;
            }
            if (atual.getCause() == atual) {
                break; // cadeia ciclica: nao existe, mas nao vale loop infinito
            }
        }
        return erro;
    }

    private static boolean ehConhecida(Throwable erro) {
        return erro instanceof PayloadInvalidoException
                || erro instanceof ClienteDesconhecidoException
                || erro instanceof RegraDeNegocioException
                || erro instanceof EventoDuplicadoException
                || erro instanceof DataIntegrityViolationException
                || (erro instanceof IllegalStateException
                        && "falha simulada".equals(erro.getMessage()));
    }

    private static String texto(Throwable erro) {
        String mensagem = erro.getMessage();
        return mensagem == null || mensagem.isBlank() ? "sem detalhe" : mensagem;
    }
}
