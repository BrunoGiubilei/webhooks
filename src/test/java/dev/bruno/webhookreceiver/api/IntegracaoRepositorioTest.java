package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class IntegracaoRepositorioTest {

    @Test
    void mascaraEscondeOMeioDoSegredo() {
        assertThat(IntegracaoRepositorio.mascarar("segredo-super-secreto")).isEqualTo("se****to");
        assertThat(IntegracaoRepositorio.mascarar("abc")).isEqualTo("****");
        assertThat(IntegracaoRepositorio.mascarar(null)).isEqualTo("****");
    }

    @Test
    void segredoGeradoTem64HexEDifereACadaChamada() {
        String primeiro = IntegracaoRepositorio.gerarSegredo();

        assertThat(primeiro).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(primeiro).isNotEqualTo(IntegracaoRepositorio.gerarSegredo());
    }
}
