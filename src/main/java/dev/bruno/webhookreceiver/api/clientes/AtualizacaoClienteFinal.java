package dev.bruno.webhookreceiver.api.clientes;

/** Alteracao parcial do cadastro: nome e/ou status. Campos nulos ficam como estao. */
public record AtualizacaoClienteFinal(String nome, String status) {
}
