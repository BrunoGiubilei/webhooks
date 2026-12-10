package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.bruno.webhookreceiver.api.clientes.ClienteFinalRepositorio;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/** Modo estrito de VENDAS sem banco: prova que a venda vai para a DLT, sem tocar no cadastro. */
@ExtendWith(MockitoExtension.class)
class ProcessadorVendasEstritoTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private MovimentadorEstoque movimentador;

    @Mock
    private ClienteFinalRepositorio clientesFinais;

    private ProcessadorVendas processador;

    @BeforeEach
    void preparar() {
        var props = new WebhookProperties("segredo", new WebhookProperties.Retry(0, 0),
                new WebhookProperties.Assinatura(true, 300), new WebhookProperties.Publicacao(5000),
                false, new WebhookProperties.Vendas(true));
        processador = new ProcessadorVendas(jdbc, new ObjectMapper(), movimentador, clientesFinais, props);
        when(movimentador.resolverEmpresa("empresaA"))
                .thenReturn(new MovimentadorEstoque.Empresa(1L, "empresaA", false));
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(), any())).thenReturn(false);
    }

    @Test
    void vendaSemDocumentoNemClienteId_emModoEstrito_eClienteDesconhecido() {
        var contexto = new ContextoEvento("empresaA", "ERP", "VENDAS", 1L);
        String body = """
                {"numero":"P-1","deposito":"01","cliente":"Fulano",
                 "itens":[{"sku":"QM-500","quantidade":1}]}
                """;

        assertThatThrownBy(() -> processador.processar(contexto, body))
                .isInstanceOf(ClienteDesconhecidoException.class)
                .hasMessageContaining("modo estrito");
        verifyNoInteractions(clientesFinais);
    }

    @Test
    void vendaComDocumentoInvalido_ePayloadInvalidoAntesDoCadastro() {
        var contexto = new ContextoEvento("empresaA", "ERP", "VENDAS", 1L);
        String body = """
                {"numero":"P-1","deposito":"01","clienteDocumento":"123",
                 "itens":[{"sku":"QM-500","quantidade":1}]}
                """;

        assertThatThrownBy(() -> processador.processar(contexto, body))
                .isInstanceOf(PayloadInvalidoException.class)
                .hasMessageContaining("clienteDocumento");
        verifyNoInteractions(clientesFinais);
    }
}
