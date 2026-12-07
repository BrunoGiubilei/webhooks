package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import dev.bruno.webhookreceiver.api.ClienteRepositorio;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SegredoServiceTest {

    @Mock
    private ClienteRepositorio clientes;

    private SegredoService servico(boolean exigirCliente) {
        return new SegredoService(clientes,
                new WebhookProperties("segredo-global", new WebhookProperties.Retry(1000, 2), exigirCliente));
    }

    @Test
    void usaOSegredoDoClienteQuandoExiste() {
        when(clientes.segredoAtivo("empresaA", "PROTHEUS")).thenReturn(Optional.of("segredo-do-cliente"));

        assertThat(servico(false).buscar("empresaA", "PROTHEUS")).contains("segredo-do-cliente");
        assertThat(servico(true).buscar("empresaA", "PROTHEUS")).contains("segredo-do-cliente");
    }

    @Test
    void semCliente_caiNoSegredoGlobalQuandoNaoEEstrito() {
        when(clientes.segredoAtivo("empresaB", "BLING")).thenReturn(Optional.empty());

        assertThat(servico(false).buscar("empresaB", "BLING")).contains("segredo-global");
    }

    @Test
    void semCliente_emModoEstrito_retornaVazio() {
        when(clientes.segredoAtivo("empresaB", "BLING")).thenReturn(Optional.empty());

        assertThat(servico(true).buscar("empresaB", "BLING")).isEmpty();
    }
}
