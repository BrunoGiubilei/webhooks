-- Tabela de estudo para o item 4 (SQL). Não mexe na tabela webhook real.
DROP TABLE IF EXISTS webhook_teste;

CREATE TABLE webhook_teste AS
SELECT * FROM webhook WHERE false;

-- 300 mil eventos, empresa/erp/evento/status sorteados de forma uniforme
-- (floor evita o arredondamento do cast para int)
INSERT INTO webhook_teste (id, empresa, erp, evento, hash_body, request, response,
                           status, tentativas, agendado_para, kafka_particao,
                           kafka_offset, criado_em, atualizado_em)
SELECT g,
       'empresa' || chr(65 + floor(x.empresa * 5)::int),
       CASE WHEN x.erp < 0.5 THEN 'erp-exemplo' ELSE 'erp-outro' END,
       (ARRAY['VENDAS', 'ESTOQUE', 'PRODUTOS', 'NOTA_FISCAL'])[1 + floor(x.evento * 4)::int],
       md5(g::text) || md5((g * 7)::text),
       '{"seq":' || g || '}',
       CASE WHEN x.r < 0.85 THEN 'ok' END,
       CASE WHEN x.r < 0.03 THEN 1
            WHEN x.r < 0.06 THEN 4
            WHEN x.r < 0.07 THEN 2
            WHEN x.r < 0.15 THEN 5
            ELSE 3 END,
       CASE WHEN x.r < 0.30 THEN 1 ELSE 0 END,
       CASE WHEN x.r < 0.10 THEN now() - (x.agendado * interval '30 days')
            ELSE now() END,
       g % 3,
       g / 3,
       now() - (g || ' seconds')::interval,
       now() - (g || ' seconds')::interval
FROM generate_series(1, 300000) AS g
CROSS JOIN LATERAL (
    SELECT random() AS r, random() AS empresa, random() AS erp,
           random() AS evento, random() AS agendado
    WHERE g > 0   -- correlaciona com g, senão o planner avalia o subselect uma vez só
) AS x;

-- 1.000 duplicados de negócio: mesmo hash_body, offset novo, status 5
INSERT INTO webhook_teste (id, empresa, erp, evento, hash_body, request, response,
                           status, tentativas, agendado_para, kafka_particao,
                           kafka_offset, criado_em, atualizado_em)
SELECT 400000 + id, empresa, erp, evento, hash_body, request, 'duplicado',
       5, 0, now(), kafka_particao, kafka_offset + 200000, now(), now()
FROM webhook_teste
WHERE status = 3 AND id <= 1000;

ANALYZE webhook_teste;

-- índices do projeto real + variações para comparar
CREATE INDEX ix_teste_dedup      ON webhook_teste (empresa, erp, evento, hash_body);
CREATE INDEX ix_teste_fila       ON webhook_teste (agendado_para) WHERE status IN (1, 4);
CREATE INDEX ix_teste_fila_tod   ON webhook_teste (agendado_para);
CREATE INDEX ix_teste_negocio    ON webhook_teste (empresa, erp, evento, hash_body,
                                                   criado_em DESC, id DESC)
                                  INCLUDE (status);
