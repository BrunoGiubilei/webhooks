\echo '--- SESSAO A: pega 3 eventos e segura 10s (transacao aberta) ---'
BEGIN;
SELECT id, status, agendado_para
FROM webhook_teste
WHERE status IN (1, 4)
ORDER BY agendado_para, id
LIMIT 3
FOR UPDATE SKIP LOCKED;
SELECT pg_sleep(10);
COMMIT;
