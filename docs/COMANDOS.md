# COMANDOS — receitas de terminal

## Subir/derrubar infraestrutura
```bash
docker compose up -d                 # kafka + postgres
docker compose ps
docker compose logs postgres | tail -20
docker compose down                  # para (mantém volume do Postgres)
docker compose down -v postgres      # CUIDADO: apaga os dados do Postgres
docker compose config --quiet && echo "YAML OK"
```

## Aplicação e testes
```bash
./mvnw test
./mvnw -Dtest=WebhookControllerTest test
MAVEN_OPTS="-Xmx512m" ./mvnw spring-boot:run 2>&1 | tee -a app.log
./scripts/testar-webhooks.sh
URL=http://localhost:8080/webhooks SEGREDO=troque-isto ./scripts/testar-webhooks.sh
grep -E "chave=|partitions assigned|Started WebhookReceiverApplication" app.log
```

## Kafka (CLI dentro do container)
```bash
KAFKA=$(docker ps -qf ancestor=apache/kafka:3.9.0)

# estado do consumer group (LAG, offsets)
docker exec -it $KAFKA /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group processador-webhooks

# voltar o grupo ao início (com a app PARADA)
docker exec $KAFKA /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --group processador-webhooks \
  --topic webhooks --reset-offsets --to-earliest --execute

# pular para o fim do tópico (com a app PARADA) — útil depois de um teste de falha
docker exec $KAFKA /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --group processador-webhooks \
  --topic webhooks --reset-offsets --to-latest --execute

# listar e descrever tópicos
docker exec $KAFKA /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
docker exec $KAFKA /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --topic webhooks

# ler um tópico (ex.: a DLT)
docker exec $KAFKA /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic webhooks-dlt --from-beginning \
  --property print.key=true --property print.headers=true

# atenção: Spring Kafka 4.x usa o sufixo "-dlt" no tópico (era ".DLT" na 3.x)
```

## Falha, retry, DLT e status 4
```bash
# 1) enviar evento que sempre falha (body contém "falhar":true)
BODY='{"falhar":true,"data":"2026-12-01T00:00:00Z"}'
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "troque-isto" | awk '{print $NF}')
curl -i -X POST http://localhost:8080/webhooks \
  -H 'Content-Type: application/json' \
  -H "X-Signature: $SIG" -H 'X-Empresa: empresaFalha' -H 'X-Erp: PROTHEUS' -H 'X-Evento: VENDAS' \
  -d "$BODY"

# 2) ver as 3 tentativas e o registro do status 4 no log da app
grep -E "chave=empresaFalha|tentativa|status 4" app.log

# 3) ver a mensagem na DLT com headers de origem
KAFKA=$(docker ps -qf ancestor=apache/kafka:3.9.0)
docker exec $KAFKA /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic webhooks-dlt --from-beginning \
  --timeout-ms 5000 --property print.key=true --property print.headers=true

# 4) conferir no banco (status 4, tentativas = 3, response com a excecao)
docker compose exec -T postgres psql -U webhooks -d webhooks \
  -c "SELECT status, tentativas, kafka_particao, kafka_offset, left(response, 50) FROM webhook WHERE status = 4"

# 5) LAG deve voltar a 0: offset confirmado depois que a DLT aceitou a mensagem
docker exec -it $KAFKA /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group processador-webhooks
```

## Crash de verdade (experimento at-least-once)
```bash
# o [W] evita que o pkill case com a própria linha de comando do shell
pkill -9 -f "[W]ebhookReceiverApplication"
```

## Postgres
```bash
docker compose exec postgres psql -U webhooks -d webhooks            # interativo
docker compose exec -T postgres psql -U webhooks -d webhooks -c 'SELECT status, count(*) FROM webhook GROUP BY status ORDER BY status'
docker compose exec -T postgres psql -U webhooks -d webhooks -c 'TRUNCATE webhook'
docker compose exec -T postgres psql -U webhooks -d webhooks -c '\d webhook'
```

## Assinatura HMAC manual (para curl)
```bash
BODY='{"produto":"X","data":"2026-12-01T00:00:00Z"}'
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "troque-isto" | awk '{print $NF}')
curl -i -X POST http://localhost:8080/webhooks \
  -H 'Content-Type: application/json' \
  -H "X-Signature: $SIG" -H 'X-Empresa: empresaX' -H 'X-Erp: PROTHEUS' -H 'X-Evento: VENDAS' \
  -d "$BODY"
```

## Git
```bash
git status
git log --oneline -10
git add <arquivos> && git commit -m "Mensagem imperativa sem acento"
```
