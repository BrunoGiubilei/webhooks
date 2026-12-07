package dev.bruno.webhookreceiver.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Erros da API em JSON pequeno e previsivel para o console exibir. */
@RestControllerAdvice
public class TratadorErros {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErroApi> tratar(ResponseStatusException erro) {
        return ResponseEntity.status(erro.getStatusCode())
                .body(new ErroApi(erro.getStatusCode().value(), erro.getReason()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErroApi> tratarValidacao(MethodArgumentNotValidException erro) {
        String mensagem = erro.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(campo -> campo.getField() + ": " + campo.getDefaultMessage())
                .orElse("requisicao invalida");
        return ResponseEntity.badRequest().body(new ErroApi(HttpStatus.BAD_REQUEST.value(), mensagem));
    }
}
