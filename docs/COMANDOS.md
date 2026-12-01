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

# listar e descrever tópicos
docker exec $KAFKA /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
docker exec $KAFKA /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --topic webhooks

# ler um tópico (ex.: a DLT, quando existir)
docker exec $KAFKA /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic webhooks.DLT --from-beginning
```

## Crash de verdade (experimento at-least-once)
```bash
pkill -9 -f WebhookReceiverApplication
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
