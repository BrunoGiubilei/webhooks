package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DocumentoFiscalTest {

    @Test
    void normalizaRemovendoPontuacao() {
        assertThat(DocumentoFiscal.normalizar("529.982.247-25")).isEqualTo("52998224725");
        assertThat(DocumentoFiscal.normalizar("11.222.333/0001-81")).isEqualTo("11222333000181");
        assertThat(DocumentoFiscal.normalizar(null)).isNull();
    }

    @Test
    void aceitaCpfECnpjComDigitosCorretos() {
        assertThat(DocumentoFiscal.valido("52998224725")).isTrue();
        assertThat(DocumentoFiscal.valido("11222333000181")).isTrue();
    }

    @Test
    void rejeitaDigitoVerificadorErrado() {
        assertThat(DocumentoFiscal.valido("52998224724")).isFalse();
        assertThat(DocumentoFiscal.valido("11222333000180")).isFalse();
    }

    @Test
    void rejeitaSequenciasRepetidasTamanhoErradoENulo() {
        assertThat(DocumentoFiscal.valido("11111111111")).isFalse();
        assertThat(DocumentoFiscal.valido("00000000000000")).isFalse();
        assertThat(DocumentoFiscal.valido("123")).isFalse();
        assertThat(DocumentoFiscal.valido("123456789012345")).isFalse();
        assertThat(DocumentoFiscal.valido(null)).isFalse();
    }
}
