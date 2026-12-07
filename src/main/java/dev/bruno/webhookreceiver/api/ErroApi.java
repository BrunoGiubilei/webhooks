package dev.bruno.webhookreceiver.api;

/** Corpo de erro da API do console, sempre com o status HTTP repetido dentro. */
public record ErroApi(int status, String mensagem) {
}
