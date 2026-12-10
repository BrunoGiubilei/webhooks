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
# (assinatura v1: sem X-Signature-Version; vale enquanto aceitar-v1=true)
BODY='{"falhar":true,"data":"2026-12-01T00:00:00Z"}'
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "troque-isto" | awk '{print $NF}')
curl -i -X POST http://localhost:8080/webhooks \
  -H 'Content-Type: application/json' \
  -H "X-Signature: $SIG" -H 'X-Empresa: empresaFalha' -H 'X-Erp: erp-exemplo' -H 'X-Evento: VENDAS' \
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

## Parar SÓ o consumidor (controller continua aceitando)
```bash
# mata a app inteira, sobe sem consumidor: POST /webhooks segue dando 202,
# o grupo fica sem membros e o LAG cresce (é o experimento 3 do painel)
pkill -f "[W]ebhookReceiverApplication"
./mvnw spring-boot:run -Dspring-boot.run.profiles=local \
  -Dspring-boot.run.arguments=--spring.kafka.listener.auto-startup=false

# gerar carga com o consumidor parado e ver o atraso acumular
./scripts/simular-carga.py --taxa 5 --segundos 8 --sem-falhas
KAFKA=$(docker ps -qf ancestor=apache/kafka:3.9.0)
docker exec $KAFKA /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group processador-webhooks

# subir normal: o lag drena e webhook_eventos_total mostra o que estava na fila
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
curl -s localhost:8080/actuator/prometheus | grep -E 'records_consumed_total|webhook_eventos_total'
```

## Metricas, simulador de carga e painel
```bash
# dependencias Python (uma vez; precisa de python3.12-venv instalado)
python3 -m venv .venv
./.venv/bin/pip install streamlit

# app com metricas expostas (perfil local)
./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# conferir o endpoint OpenMetrics
curl -s localhost:8080/actuator/prometheus | grep '^webhook_eventos_total'
curl -s localhost:8080/actuator/prometheus | grep -E '^webhook_(lag_broker|status)'
curl -s localhost:8080/actuator/prometheus | grep records_lag_max   # lag do CLIENTE (congela no retry)

# carga simulada: 15 req/s por 60 s, 10% duplicado, 5% falha
./scripts/simular-carga.py --taxa 15 --segundos 60 --pct-duplicado 10 --pct-falha 5
./scripts/simular-carga.py --sem-falhas        # consumidor acompanha a carga
./scripts/simular-carga.py --taxa 600 --threads 16 --segundos 20   # acima da capacidade: lag sobe
./scripts/simular-carga.py --taxa 30 --empresas 5 --segundos 0   # 0 = ate Ctrl+C
# medido nesta maquina: o consumidor acompanha ~200 req/s; a partir de ~600 o lag cresce

# painel (outro terminal): http://localhost:8501
./.venv/bin/streamlit run scripts/painel.py
```

## Cenarios guiados (menu)
```bash
./scripts/cenarios.sh          # menu: 1 base, 2 sobrecarga, 3 consumidor morto,
                               #       4 falha em massa, 5 so duplicata, 6 situacao, 7 restaurar
./scripts/cenarios.sh 3        # roda direto
DURACAO=10 ./scripts/cenarios.sh 2   # encurta a carga (teste do script)

# o script: sobe kafka/postgres, sobe/para a app (com e sem consumidor),
# roda o simulador, mostra LAG, metricas e contagem por status no fim.
# cada cenario termina com conferencias OK/FALHOU e o script sai com 1 se falhar
# log da app em app-cenario.log
# ao iniciar cada cenario ele escreve app-cenario.marco, e o painel zera o
# historico ao detectar o arquivo novo (pico de 600 req/s nao achata teste de 6)
```

## Kafka: LAG e offsets
```bash
K=$(docker ps -qf ancestor=apache/kafka:3.9.0)

# LAG por particao (coluna 6) e quem esta consumindo
docker exec "$K" /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group processador-webhooks

# descartar backlog de teste (grupo SEM membros!): so quando o dado e descartavel
docker exec "$K" /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --group processador-webhooks --topic webhooks \
  --reset-offsets --to-latest --execute

# ver o que esta pendente sem consumir (nao mexe em offset)
docker exec "$K" /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic webhooks --partition 1 --offset 21348 \
  --max-messages 20
```

## Postgres
```bash
docker compose exec postgres psql -U webhooks -d webhooks            # interativo
docker compose exec -T postgres psql -U webhooks -d webhooks -c 'SELECT status, count(*) FROM webhook GROUP BY status ORDER BY status'
docker compose exec -T postgres psql -U webhooks -d webhooks -c 'TRUNCATE webhook'
docker compose exec -T postgres psql -U webhooks -d webhooks -c '\d webhook'

# reconciliacao do estoque: saldo materializado x saldo da ultima movimentacao
docker compose exec -T postgres psql -U webhooks -d webhooks -c "SELECT s.produto_id, s.deposito_id, s.quantidade, m.saldo_novo FROM estoque s LEFT JOIN LATERAL (SELECT saldo_novo FROM movimentacao_estoque WHERE produto_id=s.produto_id AND deposito_id=s.deposito_id ORDER BY id DESC LIMIT 1) m ON true WHERE s.quantidade <> COALESCE(m.saldo_novo, 0)"
```

## Assinatura HMAC manual (para curl)
```bash
# v2: assina empresa, ERP, evento, timestamp e body (campos separados por \n).
BODY='{"produto":"X","data":"2026-12-01T00:00:00Z"}'
TS=$(date +%s)
SIG=$(printf '%s\n%s\n%s\n%s\n%s' empresaX erp-exemplo VENDAS "$TS" "$BODY" \
  | openssl dgst -sha256 -hmac "troque-isto" | awk '{print $NF}')
curl -i -X POST http://localhost:8080/webhooks \
  -H 'Content-Type: application/json' \
  -H "X-Signature: $SIG" -H 'X-Signature-Version: v2' -H "X-Timestamp: $TS" \
  -H 'X-Empresa: empresaX' -H 'X-Erp: erp-exemplo' -H 'X-Evento: VENDAS' \
  -d "$BODY"

# v1 (legada, só o body): sem X-Signature-Version/X-Timestamp.
# Aceita enquanto webhook.assinatura.aceitar-v1=true (padrão durante a migração).
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "troque-isto" | awk '{print $NF}')
curl -i -X POST http://localhost:8080/webhooks \
  -H 'Content-Type: application/json' \
  -H "X-Signature: $SIG" -H 'X-Empresa: empresaX' -H 'X-Erp: erp-exemplo' -H 'X-Evento: VENDAS' \
  -d "$BODY"
```

- A janela do `X-Timestamp` é `webhook.assinatura.janela-segundos` (padrão 300 s; fora dela → 401).

## Kubernetes (k3d)
```bash
# build + import da imagem no cluster (o no do k3d nao puxa do docker local)
./mvnw -DskipTests package
docker build -t webhook-receiver:0.0.1 .
k3d image import webhook-receiver:0.0.1 -c webhooks

# manifests
kubectl apply -f k8s/
kubectl get pods,deploy,svc,hpa
kubectl rollout status deployment/webhook-receiver
kubectl logs -l app=webhook-receiver --tail=50
kubectl logs -l app=webhook-receiver --previous   # por que a tentativa anterior morreu
kubectl describe pod -l app=webhook-receiver

# testar de fora do cluster (Service ClusterIP nao tem IP publico)
kubectl port-forward svc/webhook-receiver 8080:80
./scripts/testar-webhooks.sh

# DNS: host.k3d.internal deve apontar para o gateway da rede do k3d
docker network inspect k3d-webhooks -f '{{range .IPAM.Config}}{{.Gateway}}{{end}}'
kubectl -n kube-system patch configmap coredns --type merge \
  -p '{"data":{"NodeHosts":"172.19.0.3 k3d-webhooks-server-0\n172.19.0.1 host.k3d.internal\n"}}'
kubectl -n kube-system rollout restart deployment coredns
kubectl run dnsdebug --restart=Never --image=busybox:1.36 --command -- nslookup host.k3d.internal

# destravar pod preso (CreateContainerError) e ver estado do cluster
kubectl delete pod -l app=webhook-receiver
kubectl top pods        # exige metrics-server; sem ele o HPA fica <unknown>
```

## Jenkins local (CI)
```bash
# 1) uma vez: plugins no volume
#    (o jenkins-plugin-cli grava em /usr/share/jenkins/ref por padrao; aponte o diretorio!)
docker volume create jenkins_home
docker run --rm --user root --entrypoint jenkins-plugin-cli \
  -v jenkins_home:/var/jenkins_home jenkins/jenkins:lts-jdk21 \
  --plugins configuration-as-code git workflow-aggregator junit timestamper job-dsl pipeline-stage-view \
  --plugin-download-directory /var/jenkins_home/plugins

# 2) subir o Jenkins
#    --network host: enxerga kafka/postgres em localhost e o docker do host.
#    O job "webhook-receiver" e criado pelo ci/jenkins.yaml (JCasC).
docker run -d --name jenkins --network host --user root \
  -e JENKINS_OPTS="--httpPort=8090" \
  -e JAVA_OPTS="-Xmx512m -Djenkins.install.runSetupWizard=false -Dhudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT=true" \
  -e MAVEN_OPTS="-Xmx512m" \
  -e CASC_JENKINS_CONFIG=/var/jenkins_home/casc/jenkins.yaml \
  -v jenkins_home:/var/jenkins_home \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -v /home/bruno/estudo/webhooks:/workspace \
  -v /home/bruno/.kube:/root/.kube \
  -v /home/bruno/.m2:/root/.m2 \
  -v /usr/bin/docker:/usr/local/bin/docker \
  -v /home/bruno/.local/bin/kubectl:/usr/local/bin/kubectl \
  -v /home/bruno/.local/bin/k3d:/usr/local/bin/k3d \
  -v /home/bruno/estudo/webhooks/ci:/var/jenkins_home/casc \
  jenkins/jenkins:lts-jdk21

# 3) o repo montado pertence a outro usuario: git recusa com "dubious ownership"
docker exec jenkins git config --global --add safe.directory /workspace
docker exec jenkins git config --global --add safe.directory /workspace/.git

# UI: http://localhost:8090

# 4) disparar build e acompanhar (o crumb e amarrado ao cookie de sessao)
COOKIE=/tmp/opencode/jenkins.cookies
CRUMB=$(curl -s -c $COOKIE localhost:8090/crumbIssuer/api/json \
  | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d["crumbRequestField"]+": "+d["crumb"])')
curl -s -b $COOKIE -X POST -H "$CRUMB" localhost:8090/job/webhook-receiver/build
curl -s localhost:8090/job/webhook-receiver/lastBuild/consoleText | tail -50

# 4b) ou pelo script (faz as checagens e acompanha o build):
./scripts/jenkins.sh start        # container + safe.directory + espera a 8090
./scripts/jenkins.sh status       # container, HTTP, ultimo build e estado do k3d
./scripts/jenkins.sh build        # DEPLOY=false: testa e empacota sem publicar
./scripts/jenkins.sh deploy       # preflight + DEPLOY=true, acompanha o console
./scripts/jenkins.sh logs 120     # console do ultimo build
./scripts/jenkins.sh stop         # para o container (volume jenkins_home fica)

# Dia a dia do deploy pela UI (http://localhost:8090), antes de apertar Build:
# 1. git status limpo: o job builda o HEAD do repo, nao a pasta de trabalho
# 2. docker compose up -d          (Kafka + Postgres: os testes de integracao precisam)
# 3. k3d cluster list             (no Ready; ./scripts/plataforma.sh start repara apos reboot)
# 4. docker start jenkins         (se o container estiver parado)
# 5. pare a app local            (Hikari 10 + pod 10 + testes 10 estoura max_connections=30)
# 6. kubectl scale deployment/webhook-receiver --replicas=1
#    (o `plataforma.sh stop` deixa em 0; com 0 o smoke test via port-forward falha)
# 7. job webhook-receiver -> Build with Parameters -> DEPLOY marcado -> Build
#    DEPLOY desmarcado = so testes/pacote/imagem, sem publicar no cluster
```

## Plataforma (SPA + API)
```bash
# um comando para o ambiente inteiro (infra + app com a SPA embutida), com links
./scripts/plataforma.sh start            # app no k3d (ou local se nao houver cluster)
./scripts/plataforma.sh start --local    # forca o Spring Boot local (perfil local)
./scripts/plataforma.sh status           # o que esta no ar + links
./scripts/plataforma.sh stop             # derruba app/infra e limpa imagens, cache e volumes sem uso
# o stop roda: docker image prune -a; docker builder prune;
#               docker container prune; docker volume prune
# volume prune sem -a preserva volumes NOMEADOS (webhooks_pgdata, jenkins_home,
# k3d-webhooks-images): os dados do Postgres continuam. Para apagar tudo,
# inclusive o banco: docker volume prune -a
# o start seguinte baixa/refaz o que faltar (imagem da app, se preciso)

# a SPA abre no proprio Spring Boot: http://localhost:8080
# dev do front com hot reload (API na 8080):
cd plataforma-web && npm run dev         # http://localhost:5173 (proxy /api)
cd plataforma-web && npm test           # Vitest
cd plataforma-web && npm run test:e2e   # Playwright (API no ar)

# uma vez: dependencias Python do laboratorio (painel.py)
python3 -m venv .venv
./.venv/bin/pip install -r scripts/requirements.txt

# backup antes de migrar (sempre!)
docker compose exec -T postgres pg_dump -U webhooks webhooks > /tmp/opencode/backup.sql

# schema agora e do Flyway (a app aplica no boot; o plugin roda na mao)
./mvnw flyway:info                     # versoes aplicadas x pendentes
./mvnw flyway:migrate                  # aplica o que falta no banco de application.yml
./mvnw flyway:migrate -Dflyway.url=jdbc:postgresql://localhost:5433/outro_banco
./mvnw flyway:info -Dflyway.url=... -Dflyway.user=... -Dflyway.password=...
# banco antigo (sem flyway_schema_history): -Dflyway.baselineOnMigrate=true -Dflyway.baselineVersion=1
# nunca edite migracao aplicada: o checksum muda e o Flyway recusa. Crie a V3.
```

Usuarios de estudo (seed so com a tabela `usuario` vazia; env sobrescreve): `admin`/`admin123` (ADMIN, OPERADOR) e `operador`/`operador123` (OPERADOR). Depois do seed, gerencie em Usuários no console (hash BCrypt no banco). HTTP Basic sem TLS so serve para estudo local; em producao o console fica atras de HTTPS.

```bash
# API do console (todos os /api/** pedem credencial)
AUTH='-u admin:admin123'
curl -s $AUTH localhost:8080/api/sessao
curl -s $AUTH 'localhost:8080/api/eventos?limite=5&status=3'
curl -s $AUTH localhost:8080/api/eventos/resumo
curl -s $AUTH localhost:8080/api/eventos/opcoes
curl -s $AUTH localhost:8080/api/eventos/171776
curl -s $AUTH 'localhost:8080/api/dlt?limite=5'
curl -s $AUTH -X POST localhost:8080/api/dlt/1-12/reprocessar        # ADMIN
curl -s $AUTH -X POST localhost:8080/api/simulacao -H 'Content-Type: application/json' \
  -d '{"taxa":10,"duracaoSegundos":30,"empresas":3,"percentualFalha":2,"percentualDuplicado":13,"semFalhas":false}'
curl -s $AUTH localhost:8080/api/simulacao
curl -s $AUTH -X DELETE localhost:8080/api/simulacao

# envio de webhook pelo console: a API assina com o segredo da integração
curl -s $AUTH -X POST localhost:8080/api/webhooks -H 'Content-Type: application/json' \
  -d '{"empresa":"empresa-exemplo","erp":"erp-exemplo","evento":"ESTOQUE","body":"{\"sku\":\"QM-500\"}"}'

# integrações e segredo por integração (ADMIN)
curl -s $AUTH localhost:8080/api/integracoes
curl -s $AUTH -X POST localhost:8080/api/integracoes -H 'Content-Type: application/json' \
  -d '{"empresa":"empresaA","erp":"erp-exemplo","ativo":true}'      # sem segredo: a API gera e mostra uma vez
curl -s $AUTH -X POST localhost:8080/api/integracoes -H 'Content-Type: application/json' \
  -d '{"empresa":"empresaA","erp":"erp-exemplo","segredo":"segredo-da-integracao-A","ativo":true}'
curl -s $AUTH -X PUT localhost:8080/api/integracoes/1 -H 'Content-Type: application/json' \
  -d '{"segredo":"segredo-rotacionado","ativo":true}'

# cadastros do modelo ERP (leitura autenticada; POST/PUT so ADMIN)
curl -s $AUTH localhost:8080/api/cadastros/empresas
curl -s $AUTH localhost:8080/api/cadastros/erps
curl -s $AUTH localhost:8080/api/cadastros/eventos
curl -s $AUTH localhost:8080/api/cadastros/depositos
curl -s $AUTH -X POST localhost:8080/api/cadastros/empresas -H 'Content-Type: application/json' \
  -d '{"nome":"empresaNova","cnpj":"12.345.678/0001-90","permitirEstoqueNegativo":true,"ativo":true}'
curl -s $AUTH -X POST localhost:8080/api/cadastros/eventos -H 'Content-Type: application/json' \
  -d '{"codigo":"DEVOLUCAO","nome":"Devolucao","descricao":"","ativo":true}'
curl -s $AUTH -X PUT localhost:8080/api/cadastros/eventos/5 -H 'Content-Type: application/json' \
  -d '{"codigo":"DEVOLUCAO","nome":"Devolucao","descricao":"","ativo":false}'   # some do seletor
curl -s $AUTH -X POST localhost:8080/api/cadastros/depositos -H 'Content-Type: application/json' \
  -d '{"empresaId":1,"codigo":"02","nome":"Secundario","ativo":true}'

# estoque: produto + evento ESTOQUE (a API assina) + consultas
curl -s $AUTH -X POST localhost:8080/api/produtos -H 'Content-Type: application/json' \
  -d '{"empresaId":1,"sku":"QM-500","codbarras":"7891234567890","nome":"Queijo Minas 500g"}'
curl -s $AUTH 'localhost:8080/api/produtos?empresaId=1'
curl -s $AUTH -X POST localhost:8080/api/webhooks -H 'Content-Type: application/json' \
  -d '{"empresa":"empresa-exemplo","erp":"erp-exemplo","evento":"ESTOQUE","body":"{\"sku\":\"QM-500\",\"deposito\":\"01\",\"tipo\":\"ENTRADA\",\"quantidade\":12}"}'
curl -s $AUTH localhost:8080/api/estoque
curl -s $AUTH 'localhost:8080/api/estoque/movimentacoes?limite=5'

# eventos de negocio: PRODUTOS (upsert), NOTA_FISCAL (entrada), VENDAS (baixa)
curl -s $AUTH -X POST localhost:8080/api/webhooks -H 'Content-Type: application/json' \
  -d '{"empresa":"empresa-exemplo","erp":"erp-exemplo","evento":"PRODUTOS","body":"{\"sku\":\"QM-300\",\"nome\":\"Queijo 300g\",\"unidade\":\"UN\"}"}'
curl -s $AUTH -X POST localhost:8080/api/webhooks -H 'Content-Type: application/json' \
  -d '{"empresa":"empresa-exemplo","erp":"erp-exemplo","evento":"NOTA_FISCAL","body":"{\"numero\":\"NF-1\",\"deposito\":\"01\",\"itens\":[{\"sku\":\"QM-500\",\"quantidade\":10}]}"}'
curl -s $AUTH -X POST localhost:8080/api/webhooks -H 'Content-Type: application/json' \
  -d '{"empresa":"empresa-exemplo","erp":"erp-exemplo","evento":"VENDAS","body":"{\"numero\":\"P-1\",\"cliente\":\"Fulano\",\"clienteDocumento\":\"529.982.247-25\",\"deposito\":\"01\",\"itens\":[{\"sku\":\"QM-500\",\"quantidade\":2}]}"}'
# reenviar o mesmo numero de pedido: vira status 5 (duplicado de negocio), sem baixar de novo
# VENDAS sem clienteDocumento: 422 na borda do console; no modo estrito a DLT recebe o evento
curl -s $AUTH -X POST localhost:8080/api/webhooks -H 'Content-Type: application/json' \
  -d '{"empresa":"empresa-exemplo","erp":"erp-exemplo","evento":"VENDAS","body":"{\"numero\":\"P-2\",\"deposito\":\"01\",\"itens\":[{\"sku\":\"QM-500\",\"quantidade\":1}]}"}'

docker compose exec -T postgres psql -U webhooks -d webhooks -c 'SELECT id, empresa_id, numero, cliente, cliente_id FROM pedido ORDER BY id DESC LIMIT 3'
docker compose exec -T postgres psql -U webhooks -d webhooks -c 'SELECT id, nome, documento, status FROM cliente_final ORDER BY id DESC LIMIT 5'

# clientes finais pelo console (ADMIN escreve; todos autenticados leem)
curl -s $AUTH localhost:8080/api/clientes-finais
curl -s $AUTH -X POST localhost:8080/api/clientes-finais -H 'Content-Type: application/json' \
  -d '{"empresaId":1,"documento":"529.982.247-25","nome":"Fulano","status":"PROVISORIO"}'
curl -s $AUTH -X PUT localhost:8080/api/clientes-finais/1 -H 'Content-Type: application/json' \
  -d '{"nome":"Fulano Oficial","status":"ATIVO"}'

# usuarios do console (ADMIN): senha em texto vira BCrypt no servidor
curl -s $AUTH localhost:8080/api/usuarios
curl -s $AUTH -X POST localhost:8080/api/usuarios -H 'Content-Type: application/json' \
  -d '{"nome":"joao","senha":"senha-do-joao","perfis":["OPERADOR"],"ativo":true}'
curl -s $AUTH -X PUT localhost:8080/api/usuarios/3 -H 'Content-Type: application/json' \
  -d '{"ativo":false}'                                  # desativado nao autentica mais
curl -s $AUTH -X PUT localhost:8080/api/usuarios/3 -H 'Content-Type: application/json' \
  -d '{"senha":"senha-nova","perfis":["ADMIN","OPERADOR"]}'
```

- Paginas: Início, Gerar eventos, Eventos recebidos, DLT, Estoque, Cadastros (ADMIN), Produtos (ADMIN), Integrações (ADMIN), Usuários (ADMIN) e Métricas (reaproveita `scripts/painel.py` sem refatorar).
- Segredo da entrada: integração ativa por `(empresa, ERP)` tem precedência; sem integração, vale `webhook.segredo` enquanto `webhook.exigir-integracao=false` (`WEBHOOK_EXIGIR_INTEGRACAO=true` faz desconhecido virar 401).
- `POST /api/simulacao` inicia um agendador no servidor que publica eventos pelo mesmo `ServicoRecebimento` do receptor (resolve o segredo da integração, assina e manda no Kafka); `DELETE` para. Uma simulação por vez (409).
- `GET /api/dlt` le `webhooks-dlt` por posição (`assign`, sem entrar no grupo do processador); `POST /api/dlt/{particao}-{offset}/reprocessar` republica na origem. A mensagem original não é apagada.
- O envio de um webhook único também passa pela API (`POST /api/webhooks`): o console nunca vê o segredo HMAC da integração; quem assina é o servidor. O `POST /webhooks` continua aberto para ERPs externos, autenticados por HMAC.
- Conexao: `WEBHOOK_API_URL` (padrão `http://localhost:8080/api`), `WEBHOOK_URL`, `CONSOLE_USUARIO`/`CONSOLE_SENHA` (só para terminal/smoke test).

## Git
```bash
git status
git log --oneline -10
git add <arquivos> && git commit -m "Mensagem imperativa sem acento"
```
