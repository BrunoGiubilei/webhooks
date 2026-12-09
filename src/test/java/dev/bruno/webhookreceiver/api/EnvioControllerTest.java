package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import dev.bruno.webhookreceiver.ServicoRecebimento;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class EnvioControllerTest {

    private static final PedidoEnvio PEDIDO =
            new PedidoEnvio("empresa-exemplo", "erp-exemplo", "ESTOQUE", "{\"sku\":\"QM-500\"}");

    @Mock
    private ServicoRecebimento recebimento;

    @Mock
    private ValidadorVenda validador;

    private EnvioController controller;

    @BeforeEach
    void preparar() {
        controller = new EnvioController(recebimento, validador);
    }

    @Test
    void aceito_retorna202() {
        when(recebimento.enviar("empresa-exemplo", "erp-exemplo", "ESTOQUE", "{\"sku\":\"QM-500\"}"))
                .thenReturn(ServicoRecebimento.Resultado.ACEITO);

        var resposta = controller.enviar(PEDIDO);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void integracaoDesconhecida_retorna404() {
        when(recebimento.enviar("empresa-exemplo", "erp-exemplo", "ESTOQUE", "{\"sku\":\"QM-500\"}"))
                .thenReturn(ServicoRecebimento.Resultado.SEGREDO_DESCONHECIDO);

        assertThatThrownBy(() -> controller.enviar(PEDIDO))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
