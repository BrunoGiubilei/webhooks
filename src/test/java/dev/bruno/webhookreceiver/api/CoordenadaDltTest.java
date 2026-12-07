package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CoordenadaDltTest {

    @Test
    void parseLeParticulaEOffset() {
        var coordenada = CoordenadaDlt.parse("2-171");
        assertThat(coordenada.particao()).isEqualTo(2);
        assertThat(coordenada.offset()).isEqualTo(171L);
        assertThat(coordenada.toString()).isEqualTo("2-171");
    }

    @Test
    void parseRecusaIdInvalido() {
        assertThatThrownBy(() -> CoordenadaDlt.parse("171"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("<particao>-<offset>");
        assertThatThrownBy(() -> CoordenadaDlt.parse("a-b"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CoordenadaDlt.parse(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
