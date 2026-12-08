package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.bruno.webhookreceiver.ServicoRecebimento;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class SimulacaoServicoTest {

    @Mock
    private ServicoRecebimento recebimento;

    private SimulacaoServico novoSimulador() {
        return new SimulacaoServico(new ObjectMapper(), recebimento);
    }

    @Test
    void publicaPeloServicoDeRecebimento_eParaSozinhoNoFimDaDuracao() throws Exception {
        when(recebimento.enviar(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(ServicoRecebimento.Resultado.ACEITO);
        var simulador = novoSimulador();

        var estado = simulador.iniciar(new PedidoSimulacao(20, 1, 2, 0, 0, true));
        assertThat(estado.rodando()).isTrue();

        long prazo = System.currentTimeMillis() + 5000;
        while (simulador.estado().rodando() && System.currentTimeMillis() < prazo) {
            Thread.sleep(100);
        }

        var fim = simulador.estado();
        assertThat(fim.rodando()).isFalse();
        assertThat(fim.enviados()).isPositive();
        assertThat(fim.aceitos()).isEqualTo(fim.enviados());
        assertThat(fim.erros()).isZero();
        verify(recebimento, atLeastOnce())
                .enviar(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void segundaSimulacaoEnquantoRoda_retorna409() {
        var simulador = novoSimulador();
        try {
            simulador.iniciar(new PedidoSimulacao(5, 0, 1, 0, 0, true));

            assertThatThrownBy(() -> simulador.iniciar(new PedidoSimulacao(5, 0, 1, 0, 0, true)))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        } finally {
            simulador.parar();
        }
    }

    @Test
    void percentuaisQuePassamDe100_retorna400() {
        var simulador = novoSimulador();
        assertThatThrownBy(() -> simulador.iniciar(new PedidoSimulacao(5, 10, 1, 60, 60, false)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        simulador.parar();
    }
}
