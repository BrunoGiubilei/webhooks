package dev.bruno.webhookreceiver;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava o status 4 quando as tentativas se esgotam.
 *
 * <p>Precisa ser um bean separado e com REQUIRES_NEW: a transação do
 * {@link ProcessadorWebhook} deu rollback, então a linha do evento não existe
 * mais. Se este método fosse chamado de dentro do {@code catch} do processador,
 * a transação externa ainda seguraria o lock da unique
 * {@code (kafka_particao, kafka_offset)} e o INSERT travaria em deadlock.
 */
@Service
class RegistradorFalha {

    private static final Logger log = LoggerFactory.getLogger(RegistradorFalha.class);

    private final JdbcTemplate jdbc;

    RegistradorFalha(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void registrar(ConsumerRecord<?, ?> registro, int tentativas, Exception erro) {
        String chave = String.valueOf(registro.key());
        String body = String.valueOf(registro.value());
        // Mesma leitura do listener: headers primeiro, chave como fallback.
        var identificacao = IdentificacaoEvento.de(registro.headers(), chave);
        String mensagem = MensagemErro.descrever(erro);

        // ON CONFLICT por causa de reentrega depois de falha na recuperação:
        // acumula as tentativas em vez de zerar.
        jdbc.update("""
                INSERT INTO webhook (empresa, erp, evento, hash_body, request, response, status,
                                     tentativas, kafka_particao, kafka_offset)
                VALUES (?, ?, ?, ?, ?, ?, 4, ?, ?, ?)
                ON CONFLICT (kafka_particao, kafka_offset) DO UPDATE
                   SET status = 4,
                       response = EXCLUDED.response,
                       tentativas = webhook.tentativas + EXCLUDED.tentativas,
                       atualizado_em = now()
                """,
                identificacao.empresa(), identificacao.erp(), identificacao.evento(),
                ProcessadorWebhook.sha256(body), body, mensagem, tentativas,
                registro.partition(), registro.offset());

        // O response guarda a categoria legivel; o log guarda a excecao completa
        // com stack trace (o ultimo argumento de log.error vira o throwable).
        log.error("status 4 registrado: chave={} particao={} offset={} tentativas={}",
                chave, registro.partition(), registro.offset(), tentativas, erro);
    }
}
