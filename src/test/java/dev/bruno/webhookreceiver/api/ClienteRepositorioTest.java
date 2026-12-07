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
}
