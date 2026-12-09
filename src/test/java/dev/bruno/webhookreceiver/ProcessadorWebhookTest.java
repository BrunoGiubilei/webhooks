package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * Testa a regra do processador com o banco mockado.
 *
 * <p>Limite: não exercita o SQL de verdade nem a transação (proxy). Isso fica
 * para um teste de integração (Testcontainers/Postgres). Aqui validamos a
 * decisão: quando ignora, quando marca 5, quando marca 3 e quando estoura.
 */
@ExtendWith(MockitoExtension.class)
class ProcessadorWebhookTest {

    private static final String EMPRESA = "empresaX";
    private static final String ERP = "erp-exemplo";
    private static final String EVENTO = "VENDAS";
    private static final String BODY = "{\"pedido\":1001}";

    @Mock
    JdbcTemplate jdbc;

    @Mock
    DespachanteEventos despachante;

    @InjectMocks
    ProcessadorWebhook processador;

    @Test
    void reentrega_tecnica_nao_atualiza_nada() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
                .thenReturn(false);
        // INSERT ... ON CONFLICT DO NOTHING não devolve id = já foi processado
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());

        ResultadoWebhook resultado = processador.processar(EMPRESA, ERP, EVENTO, 2, 10, BODY);

        assertThat(resultado).isEqualTo(ResultadoWebhook.REENTREGA);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void duplicado_de_negocio_e_gravado_como_status_5_sem_processar() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(42L));

        ResultadoWebhook resultado = processador.processar(EMPRESA, ERP, EVENTO, 2, 10, BODY);

        assertThat(resultado).isEqualTo(ResultadoWebhook.DUPLICADO);
        verify(jdbc).query(contains("INSERT INTO webhook"), any(RowMapper.class),
                any(Object[].class));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void evento_novo_termina_com_status_3() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
                .thenReturn(false);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(42L));
        when(despachante.processar(any(ContextoEvento.class), anyString())).thenReturn("ok");

        ResultadoWebhook resultado = processador.processar(EMPRESA, ERP, EVENTO, 2, 10, BODY);

        assertThat(resultado).isEqualTo(ResultadoWebhook.SUCESSO);
        verify(jdbc).update(contains("status = 3"), eq("ok"), eq(42L));
    }

    @Test
    void body_com_falhar_estoura_antes_do_update() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
                .thenReturn(false);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(42L));

        assertThatThrownBy(() -> processador.processar(EMPRESA, ERP, EVENTO, 2, 10, "{\"falhar\":true}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("falha simulada");

        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(despachante, never()).processar(any(ContextoEvento.class), anyString());
    }

    @Test
    void sha256_tem_valor_conhecido() {
        // valor gerado por fora (openssl dgst -sha256), não pelo próprio código
        assertThat(ProcessadorWebhook.sha256("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
