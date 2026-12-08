package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import dev.bruno.webhookreceiver.api.IntegracaoRepositorio;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SegredoServiceTest {

    @Mock
    private IntegracaoRepositorio integracoes;

    private SegredoService servico(boolean exigirIntegracao) {
        return new SegredoService(integracoes,
                new WebhookProperties("segredo-global", new WebhookProperties.Retry(1000, 2),
                        exigirIntegracao, new WebhookProperties.Vendas(false)));
    }

    @Test
    void usaOSegredoDaIntegracaoQuandoExiste() {
        when(integracoes.segredoAtivo("empresaA", "PROTHEUS")).thenReturn(Optional.of("segredo-da-integracao"));

        assertThat(servico(false).buscar("empresaA", "PROTHEUS")).contains("segredo-da-integracao");
        assertThat(servico(true).buscar("empresaA", "PROTHEUS")).contains("segredo-da-integracao");
    }

    @Test
    void semIntegracao_caiNoSegredoGlobalQuandoNaoEEstrito() {
        when(integracoes.segredoAtivo("empresaB", "BLING")).thenReturn(Optional.empty());

        assertThat(servico(false).buscar("empresaB", "BLING")).contains("segredo-global");
    }

    @Test
    void semIntegracao_emModoEstrito_retornaVazio() {
        when(integracoes.segredoAtivo("empresaB", "BLING")).thenReturn(Optional.empty());

        assertThat(servico(true).buscar("empresaB", "BLING")).isEmpty();
    }
}
