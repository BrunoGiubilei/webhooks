package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClienteRepositorioTest {

    @Test
    void mascaraEscondeOMeioDoSegredo() {
        assertThat(ClienteRepositorio.mascarar("segredo-super-secreto")).isEqualTo("se****to");
        assertThat(ClienteRepositorio.mascarar("abc")).isEqualTo("****");
        assertThat(ClienteRepositorio.mascarar(null)).isEqualTo("****");
    }

    @Test
    void segredoGeradoTem64HexEDifereACadaChamada() {
        String primeiro = ClienteRepositorio.gerarSegredo();

        assertThat(primeiro).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(primeiro).isNotEqualTo(ClienteRepositorio.gerarSegredo());
    }
}
