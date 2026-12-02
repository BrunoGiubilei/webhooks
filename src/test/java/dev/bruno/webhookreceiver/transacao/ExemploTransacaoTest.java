package dev.bruno.webhookreceiver.transacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Prova empírica das regras do @Transactional:
 * auto-invocação não passa pelo proxy, REQUIRES_NEW só vale em outro bean
 * e exceção checked não faz rollback por padrão.
 *
 * Usa o Postgres local (porta 5433) e limpa as próprias linhas.
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
@Import({ExemploTransacao.class, TransacaoInterna.class})
class ExemploTransacaoTest {

    @Autowired
    private ExemploTransacao servico;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void limpar() {
        jdbc.update("DELETE FROM webhook WHERE empresa = ?", ExemploTransacao.MARCA);
    }

    @Test
    void autoInvocacao_ignoraRequerNova_eTudoVoltaNoRollback() {
        assertThatThrownBy(servico::autoInvocacaoComRequerNova)
                .isInstanceOf(IllegalStateException.class);

        // Nenhuma linha: o INSERT de dentro rodou na MESMA transação e caiu junto.
        assertThat(origens()).isEmpty();
    }

    @Test
    void outroBean_abreTransacaoNova_eSobreviveAoRollback() {
        assertThatThrownBy(servico::chamandoOutroBeanComRequerNova)
                .isInstanceOf(IllegalStateException.class);

        // Só a linha do bean separado sobrevive: ela comitou antes do rollback de fora.
        assertThat(origens()).containsExactly("interno-bean");
    }

    @Test
    void excecaoChecked_comitaPorPadrao() {
        assertThatThrownBy(servico::lancarChecked).isInstanceOf(Exception.class);

        // Comportamento padrão: só RuntimeException e Error fazem rollback.
        assertThat(origens()).containsExactly("checked");
    }

    @Test
    void excecaoChecked_comRollbackFor_desfaz() {
        assertThatThrownBy(servico::lancarCheckedComRollback).isInstanceOf(Exception.class);

        assertThat(origens()).isEmpty();
    }

    private List<String> origens() {
        return jdbc.queryForList(
                "SELECT evento FROM webhook WHERE empresa = ? ORDER BY evento",
                String.class, ExemploTransacao.MARCA);
    }
}
