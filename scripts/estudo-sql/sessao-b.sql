\echo '--- SESSAO B: com SKIP LOCKED, pega outros 3 sem esperar ---'
BEGIN;
SELECT id, status, agendado_para
FROM webhook_teste
WHERE status IN (1, 4)
ORDER BY agendado_para, id
LIMIT 3
FOR UPDATE SKIP LOCKED;
COMMIT;

\echo '--- SESSAO C: sem SKIP LOCKED, espera o lock (timeout de 2s) ---'
SET statement_timeout = '2s';
BEGIN;
SELECT id
FROM webhook_teste
WHERE status IN (1, 4)
ORDER BY agendado_para, id
LIMIT 3
FOR UPDATE;
ROLLBACK;
