package dev.bruno.webhookreceiver.transacao;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Experimento de estudo: o que o proxy de @Transactional faz e o que ele NÃO faz.
 * Fica em src/test para não ir para o jar; os testes importam esta classe.
 */
@Service
public class ExemploTransacao {

    /** Marca as linhas criadas pelo experimento, para limpar depois. */
    public static final String MARCA = "TESTE_TRANSACAO";

    private final JdbcTemplate jdbc;
    private final TransacaoInterna interna;
    private final AtomicInteger seq = new AtomicInteger();

    public ExemploTransacao(JdbcTemplate jdbc, TransacaoInterna interna) {
        this.jdbc = jdbc;
        this.interna = interna;
    }

    void inserir(String origem) {
        jdbc.update("""
                INSERT INTO webhook (empresa, erp, evento, hash_body, request, status, kafka_particao, kafka_offset)
                VALUES (?, 'TESTE', ?, ?, '{}', 2, 999, ?)
                """, MARCA, origem, "0".repeat(64), 900_000 + seq.incrementAndGet());
    }

    /**
     * Chama o próprio método por {@code this}: a chamada NÃO passa pelo proxy,
     * então o REQUIRES_NEW é ignorado e o INSERT roda na transação de fora.
     */
    @Transactional
    public void autoInvocacaoComRequerNova() {
        inserir("externo");
        this.internaLocalRequerNova();
        throw new IllegalStateException("falha depois da chamada interna");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void internaLocalRequerNova() {
        inserir("interno");
    }

    /** Mesmo cenário, mas chamando um bean separado: aí o proxy entra e suspende a transação de fora. */
    @Transactional
    public void chamandoOutroBeanComRequerNova() {
        inserir("externo");
        interna.inserirEmTransacaoNova();
        throw new IllegalStateException("falha depois da chamada ao outro bean");
    }

    /** Exceção checked: por padrão o Spring NÃO faz rollback, a transação comita. */
    @Transactional
    public void lancarChecked() throws Exception {
        inserir("checked");
        throw new Exception("excecao checada");
    }

    /** Mesma exceção checked, agora com rollbackFor explícito: aí desfaz. */
    @Transactional(rollbackFor = Exception.class)
    public void lancarCheckedComRollback() throws Exception {
        inserir("checked-rollback");
        throw new Exception("excecao checada");
    }
}
