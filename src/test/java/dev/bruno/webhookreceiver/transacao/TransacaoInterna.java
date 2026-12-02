package dev.bruno.webhookreceiver.transacao;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bean separado de propósito: para o proxy de transação funcionar, a chamada
 * precisa vir de FORA da classe anotada.
 */
@Service
public class TransacaoInterna {

    private final AtomicInteger seq = new AtomicInteger();
    private final JdbcTemplate jdbc;

    public TransacaoInterna(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void inserirEmTransacaoNova() {
        jdbc.update("""
                INSERT INTO webhook (empresa, erp, evento, hash_body, request, status, kafka_particao, kafka_offset)
                VALUES (?, 'TESTE', 'interno-bean', ?, '{}', 2, 999, ?)
                """, ExemploTransacao.MARCA, "0".repeat(64), 910_000 + seq.incrementAndGet());
    }
}
