package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProcessadorWebhook {

    private final JdbcTemplate jdbc;

    ProcessadorWebhook(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Registro + processamento na MESMA transação: se algo falhar, o insert
     * some junto (rollback) e o Kafka reentrega a mensagem.
     *
     * <p>Retorna o resultado para quem chamou (o listener) registrar a métrica
     * já com a transação confirmada.
     */
    @Transactional
    public ResultadoWebhook processar(String chave, int particao, long offset, String body) {
        // chave = empresa_erp_evento (limit 3 porque o evento pode ter "_", ex.: NOTA_FISCAL)
        String[] partes = chave.split("_", 3);
        String empresa = partes[0];
        String erp = partes[1];
        String evento = partes[2];
        String hash = sha256(body);

        // Duplicado de negócio: mesmo evento já processado com sucesso (status 3)
        Boolean duplicado = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM webhook
                               WHERE empresa = ? AND erp = ? AND evento = ?
                                 AND hash_body = ? AND status = 3)
                """, Boolean.class, empresa, erp, evento, hash);

        int status = Boolean.TRUE.equals(duplicado) ? 5 : 2;

        // Reentrega técnica do Kafka: mesma partição + offset => conflito => nenhuma linha
        List<Long> inseridos = jdbc.query("""
                INSERT INTO webhook (empresa, erp, evento, hash_body, request, status,
                                     kafka_particao, kafka_offset)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (kafka_particao, kafka_offset) DO NOTHING
                RETURNING id
                """, (rs, n) -> rs.getLong(1),
                empresa, erp, evento, hash, body, status, particao, offset);

        if (inseridos.isEmpty()) {
            System.out.printf("reentrega ignorada: partição=%d offset=%d%n", particao, offset);
            return ResultadoWebhook.REENTREGA;
        }

        // Falha simulada (didática): exercita retry, DLQ e status 4.
        // Fica depois do INSERT de propósito: o rollback mostra que a linha some.
        if (body.contains("\"falhar\":true")) {
            throw new IllegalStateException("falha simulada");
        }
        if (status == 5) {
            System.out.printf("duplicado de negócio (status 5): %s%n", chave);
            return ResultadoWebhook.DUPLICADO;
        }

        // Aqui entraria o trabalho real (chamar o ERP, etc.). Por enquanto, simulado.
        jdbc.update("""
                UPDATE webhook SET status = 3, response = 'ok', atualizado_em = now()
                WHERE id = ?
                """, inseridos.get(0));
        return ResultadoWebhook.SUCESSO;
    }

    static String sha256(String texto) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(texto.getBytes(UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
