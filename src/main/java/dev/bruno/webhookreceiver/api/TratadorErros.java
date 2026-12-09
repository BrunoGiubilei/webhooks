package dev.bruno.webhookreceiver.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Erros da API em JSON pequeno e previsivel para o console exibir.
 *
 * <p>Toda excecao que chega ao controller termina em {@link ErroApi}: o
 * catch-all existe para que nenhuma resposta HTTP carregue nome de classe
 * Java, SQL ou stack trace. O detalhe vai para o log da aplicacao.
 */
@RestControllerAdvice
public class TratadorErros {

    private static final Logger log = LoggerFactory.getLogger(TratadorErros.class);

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErroApi> tratar(ResponseStatusException erro) {
        int status = erro.getStatusCode().value();
        String motivo = erro.getReason() == null ? motivoPadrao(status) : erro.getReason();
        return ResponseEntity.status(erro.getStatusCode()).body(new ErroApi(status, motivo));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErroApi> tratarValidacao(MethodArgumentNotValidException erro) {
        String mensagem = erro.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(campo -> campo.getField() + ": " + campo.getDefaultMessage())
                .orElse("requisicao invalida");
        return ResponseEntity.badRequest().body(new ErroApi(HttpStatus.BAD_REQUEST.value(), mensagem));
    }

    /** JSON quebrado ou tipo errado no corpo (ex.: numero onde o record espera texto). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErroApi> tratarCorpoIlegivel(HttpMessageNotReadableException erro) {
        return ResponseEntity.badRequest().body(new ErroApi(HttpStatus.BAD_REQUEST.value(),
                "corpo da requisicao invalido: envie JSON valido no formato esperado"));
    }

    /** Query string com tipo errado, ex.: {@code ?status=abc}. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErroApi> tratarParametroInvalido(MethodArgumentTypeMismatchException erro) {
        String recebido = erro.getValue() == null ? "vazio" : String.valueOf(erro.getValue());
        return ResponseEntity.badRequest().body(new ErroApi(HttpStatus.BAD_REQUEST.value(),
                "parametro '" + erro.getName() + "' invalido: " + recebido));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErroApi> tratarParametroAusente(MissingServletRequestParameterException erro) {
        return ResponseEntity.badRequest().body(new ErroApi(HttpStatus.BAD_REQUEST.value(),
                "parametro obrigatorio ausente: " + erro.getParameterName()));
    }

    /** Violacao de unique/FK/check: o SQL cru fica no log, nao na resposta. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErroApi> tratarConflitoDeDados(DataIntegrityViolationException erro) {
        log.warn("conflito de dados na API: {}", erro.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErroApi(
                HttpStatus.CONFLICT.value(),
                "dados em conflito: registro duplicado ou referencia inexistente"));
    }

    /**
     * Rede de seguranca: qualquer excecao nao tratada vira ErroApi 500 (ou o
     * status HTTP que o proprio Spring MVC atribuiu, ex.: 405/415/404 de
     * recurso), nunca a pagina de erro padrao com a mensagem da excecao.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErroApi> tratarInesperado(Exception erro) {
        if (erro instanceof ErrorResponse resposta) {
            int status = resposta.getStatusCode().value();
            return ResponseEntity.status(resposta.getStatusCode())
                    .body(new ErroApi(status, motivoPadrao(status)));
        }
        log.error("erro inesperado na API", erro);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ErroApi(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "erro interno inesperado; consulte o log da aplicacao"));
    }

    private static String motivoPadrao(int status) {
        return switch (status) {
            case 400 -> "requisicao invalida";
            case 401 -> "nao autenticado";
            case 403 -> "sem permissao para esta operacao";
            case 404 -> "recurso nao encontrado";
            case 405 -> "metodo HTTP nao permitido neste recurso";
            case 409 -> "conflito com o estado atual do recurso";
            case 415 -> "tipo de conteudo nao suportado: envie application/json";
            case 422 -> "dados da requisicao nao puderam ser processados";
            default -> "erro HTTP " + status;
        };
    }
}
