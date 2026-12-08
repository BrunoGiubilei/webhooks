package dev.bruno.webhookreceiver.api.produtos;

/**
 * Alteracao parcial: campos nulos ficam como estao. Empresa e SKU nao mudam
 * (sao a identidade usada no payload ESTOQUE); para limpar codbarras, envie "".
 */
public record AtualizacaoProduto(String codbarras, String nome, String unidade, Boolean ativo) {
}
