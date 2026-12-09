# PLAYBOOK — subir tudo neste PC e simular um cenário real

> Leia junto com `docs/HANDOFF.md` (estado atual), `docs/COMANDOS.md` (receitas) e `docs/ESTUDOS.md` (conceitos praticados).
> Este arquivo responde: "o que eu construí aqui, como subo tudo fora do OpenCode e como isso viraria produção?"

## Visão em 30 segundos

```
simulador / testar-webhooks.sh / integração
        │  POST /webhooks (HMAC-SHA256)
        ▼
WebhookController ──► Kafka (tópico webhooks, 3 partições, chave empresa_erp_evento)
                            │
                            ▼
                     WebhookListener ──► ProcessadorWebhook (@Transactional)
                            │                    │
                            │                    ├─► Postgres (tabela webhook, status 1–5)
                            │                    └─► métricas (counter webhook.eventos)
                            ▼
                    retry 3x → DLT (webhooks-dlt) + status 4
```

A app roda de duas formas: **local** (`./mvnw spring-boot:run`, porta 8080) ou **no cluster k3d** (Deployment + Service + HPA). Kafka e Postgres estão no Docker Compose do host nos dois casos.

## 1. Inventário do que existe neste PC

| Camada | O que é | Onde |
|---|---|---|
| Recepção | Spring Boot 4.2, Java 21: HMAC-SHA256, publica no Kafka com chave `empresa_erp_evento` | `src/main/java/.../WebhookController.java` |
| Consumo | `@KafkaListener` (grupo `processador-webhooks`) → `ProcessadorWebhook` idempotente | `WebhookListener`, `ProcessadorWebhook` |
| Banco | Postgres 16, tabelas do modelo ERP (`empresa`, `erp`, `evento`, `integracao`, `cliente_final`, `pedido`, `deposito`, `produto`, `estoque`, `movimentacao_estoque`) + inbox `webhook` (status 1–5) | `src/main/resources/db/migration/` |
| Resiliência | Retry bloqueante com backoff → DLT `webhooks-dlt` → status 4 em `REQUIRES_NEW` | `KafkaConfig`, `RegistradorFalha` |
| Observabilidade | Actuator/Micrometer: counter por resultado, lag do broker por partição, gauge de status; painel Streamlit | `MetricasWebhook`, `MetricasKafka`, `MetricasStatus`, `scripts/painel.py` |
| Testes | 15 testes (Mockito no controller/processador, proxy de `@Transactional`, métricas, contexto) | `./mvnw test` |
| Empacotamento | `Dockerfile` em camadas (dependencies/app), usuário não-root | `Dockerfile` |
| Orquestração | k3d: Deployment, Service ClusterIP, ConfigMap, Secret, probes, HPA 1–5, shutdown gracioso | `k8s/` |
| CI/CD | Jenkins local (JCasC + `Jenkinsfile`), equivalente em Bitbucket Pipelines | `ci/`, `Jenkinsfile` |
| Scripts | teste de 6 cenários, simulador de carga, painel, cenários guiados, estudo de SQL | `scripts/` |

Portas usadas:

| Porta | Quem |
|---|---|
| 9092 | Kafka (listener do host) |
| 29092 | Kafka (listener do cluster k3d) |
| 5433 | Postgres (5432 do container) |
| 8080 | app (local ou `kubectl port-forward`) |
| 8090 | Jenkins |
| 8501 | painel Streamlit |
| 41185 (muda) | API do cluster k3d (LoadBalancer) |

## 2. Subir tudo fora do OpenCode

Nada aqui depende do OpenCode: são comandos de terminal. O que muda é que os processos em background precisam de um `tmux` (ou `nohup`/`systemd`) para sobreviver ao fechamento do terminal.

### 2.1 Infraestrutura (Kafka + Postgres)

```bash
cd ~/estudo/webhooks
docker compose up -d
docker compose ps                 # kafka e postgres Up
```

### 2.2 Opção A — app local (mais simples para estudar o código)

```bash
./mvnw spring-boot:run            # terminal 1; ou com perfil local:
./mvnw spring-boot:run -Dspring-boot.run.profiles=local   # expõe /actuator/prometheus
```

### 2.3 Opção B — app no cluster k3d (mais parecido com produção)

```bash
./mvnw -DskipTests package
docker build -t webhook-receiver:0.0.1 .
k3d image import webhook-receiver:0.0.1 -c webhooks
kubectl apply -f k8s/
kubectl rollout status deployment/webhook-receiver
kubectl get pods,deploy,svc,hpa         # pod 1/1 Running, HPA cpu: X%/70%
kubectl port-forward svc/webhook-receiver 8080:80   # terminal separado
```

> Se o cluster foi recriado e o pod não resolve `host.k3d.internal`, reaplique o patch de DNS do CoreDNS que está em `docs/COMANDOS.md` (seção Kubernetes).

### 2.4 Painel Streamlit

```bash
python3 -m venv .venv                  # uma vez (precisa de python3.12-venv)
./.venv/bin/pip install streamlit      # uma vez
./.venv/bin/streamlit run scripts/painel.py   # http://localhost:8501
```

O painel lê `http://localhost:8080/actuator/prometheus`: precisa do `port-forward` (cluster) ou da app local no ar.

### 2.5 Jenkins (opcional, só para o CI/CD)

```bash
# receita completa (plugins + docker run + disparo do build): docs/COMANDOS.md, seção "Jenkins local (CI)"
# UI: http://localhost:8090
```

### 2.6 Manter os processos vivos: tmux

```bash
tmux new -s app    './mvnw spring-boot:run -Dspring-boot.run.profiles=local'
tmux new -s pf     'kubectl port-forward svc/webhook-receiver 8080:80'
tmux new -s painel './.venv/bin/streamlit run scripts/painel.py'
tmux ls            # reanexar: tmux attach -t app
```

Sem tmux, ao fechar o terminal o processo recebe SIGHUP e morre (foi o que aconteceu com o painel nesta sessão).

### 2.7 Checklist rápido de "está tudo no ar"

```bash
docker compose ps                                          # kafka, postgres
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/actuator/health/readiness   # 200
./scripts/testar-webhooks.sh                               # 15 OK, 0 FALHOU
curl -s localhost:8080/actuator/prometheus | grep '^webhook_'
curl -s -o /dev/null -w '%{http_code}\n' localhost:8501     # 200 (painel)
```

## 3. Rodar os cenários guiados

`scripts/cenarios.sh` sobe/para a **app local** (`./mvnw spring-boot:run`, perfil local) e usa a porta 8080. Então, antes:

```bash
# se a app estiver no cluster, libere o caminho:
kubectl scale deployment/webhook-receiver --replicas=0
# e pare o port-forward da 8080 (Ctrl+C no terminal dele ou no tmux)
```

Depois:

```bash
./scripts/cenarios.sh          # menu
./scripts/cenarios.sh 3        # cenario 3 direto
DURACAO=10 ./scripts/cenarios.sh 2   # encurta a carga (teste do script)
```

| # | Cenário | O que observar |
|---|---|---|
| 1 | Linha de base (10 req/s, sem falhas) | counter `sucesso` sobe, LAG ~0, status 3 cresce |
| 2 | Sobrecarga (600 req/s) | LAG sobe (consumidor não acompanha), depois drena |
| 3 | Consumidor morto | controller aceita (202), grupo sem membros, LAG cresce |
| 4 | Falha em massa (20%) | retry no log, status 4, mensagens na DLT |
| 5 | Só duplicata (100%) | status 5 cresce, nada de status 3 novo |
| 6 | Situação atual | offsets do grupo, métricas e contagem por status |
| 7 | Restaurar ambiente | app normal de volta |

Cada cenário termina com conferências `OK/FALHOU` e o script sai com código 1 se algo falhar. Com o painel aberto, use o **marco de cenário**: o script grava `app-cenario.marco` e o painel zera o histórico quando o arquivo muda (a mesma ideia de um *deploy marker* no Datadog).

Depois dos cenários, para voltar ao cluster: `kubectl scale deployment/webhook-receiver --replicas=1`.

## 4. Mapa: estudo local → produção real

| Aqui no PC | Em produção |
|---|---|
| Kafka em Docker, 1 broker, RF=1 | Kafka gerenciado (MSK, Confluent, Event Hubs), 3+ brokers, replication factor 3, multi-AZ |
| Postgres em Docker na 5433 | Postgres gerenciado / Cloud SQL / Spanner, com backup, failover e connection pool |
| k3d (1 nó) | GKE/EKS/AKS com múltiplos nós e zonas |
| `port-forward` para acessar | `Service` + `Ingress`/`LoadBalancer` (tráfego HTTP) |
| Painel Streamlit | Grafana/Datadog com Prometheus raspando os pods via `ServiceMonitor` |
| Jenkins local, root, sem auth | Jenkins com LDAP/matriz de permissões, ou GitHub Actions/Bitbucket Pipelines; deploy via Argo CD/Spinnaker |
| `Secret` em base64 no git | Secret Manager/Vault + External Secrets (nada de segredo no repo) |
| HPA por CPU | KEDA escalando por **LAG** do consumer group (consumidor não escala por CPU) |
| Logs no terminal / `app.log` | Logs centralizados (Loki/ELK/Datadog) |
| HMAC com segredo padrão | Segredo por integração no cofre, rotação, TLS + SASL no Kafka |
| 8 GB, uma máquina | Capacidade distribuída, limites/requests dimensionados por carga |

O que **não muda** (e por isso foi implementado assim): idempotência por `(partição, offset)` + `hash_body`, retry com DLT, status por mensagem, chave Kafka = unidade de ordem, at-least-once com consumidor idempotente, métricas de negócio vs infra, probes separadas, shutdown gracioso.

## 5. O que este ambiente NÃO prova

- Alta disponibilidade: um broker, um nó, sem failover real.
- Segurança de produção: sem TLS/SASL, segredo padrão, Jenkins root com acesso ao docker.sock.
- Volume: a tabela é pequena; o gauge `webhook.status` com `GROUP BY` a cada 5 s ficaria caro em centenas de milhões de linhas.
- Escala de consumidor: 3 partições limitam a 3 pods úteis (o HPA de estudo sobe 5 de propósito, para mostrar 2 ociosos).
- Backup/restore, retenção, LGPD, multi-tenant de verdade.

## 6. Próximo projeto: plataforma de integração

Ideia: um "console de integração" que substitua o conjunto painel + simulador + curls por uma interface de operação, no espírito de um portal de integração de ERP.

**Funcionalidades candidatas**

- **Gerar eventos**: formulário (empresa, ERP, evento, JSON) + botão "enviar webhook assinado"; cenário multi-evento (várias linhas disparadas juntas ou em sequência, com resultado por linha); ou iniciar/parar o simulador de carga com parâmetros.
- **Gerenciar dados**: lista da tabela `webhook` com filtro por status/empresa/evento, detalhe de `request`/`response`/`tentativas`/`kafka_particao`/`kafka_offset`.
- **Operação**: ver a DLT, reprocessar uma mensagem (publicar de volta no tópico), marcar/cancelar.
- **Métricas**: taxa por resultado, LAG broker por partição, distribuição por status, taxa de erro, comparação counter x banco (o que o painel já faz).
- **Multi-integração**: cadastro de empresas/ERPs com segredo próprio (um HMAC por integração).

**Caminho sugerido (fases)**

1. ~~**Streamlit multipágina**~~ **feito em 07/12/2026** (`scripts/plataforma/`): Início (saúde + contagem por status), Gerar eventos (envio único assinado + simulador de carga), Eventos recebidos (filtros e detalhe no Postgres) e Métricas (reaproveita `scripts/painel.py`). Sem backend novo. **Aposentado em 08/12** pela SPA abaixo.
2. ~~**API Spring Boot**~~ **feito em 07/12/2026**: pacote `api/` no mesmo app (`GET /api/eventos` com filtros e paginação, `/api/eventos/resumo`, `/api/eventos/opcoes`, `/api/eventos/{id}`, `GET /api/dlt` + `POST /api/dlt/{id}/reprocessar`, `POST/GET/DELETE /api/simulacao`) e o console Streamlit consumindo a API (não fala mais com o Postgres direto).
3. ~~**Autenticação/perfis**~~ **feito em 07/12/2026**: Spring Security com HTTP Basic (perfis `ADMIN` e `OPERADOR`), login no Streamlit e segredo HMAC por integração na tabela `integracao` (rotação, mascaramento e modo estrito `webhook.exigir-integracao`).
4. ~~**SPA React+TypeScript**~~ **feito em 08/12/2026** (`plataforma-web/`, plano em `docs/PLANO-PLATAFORMA-WEB.md`): console completo em React 19 + Vite, embutido no jar pelo profile `-Pweb` e servido pelo próprio Spring Boot; Vitest + Playwright; o Streamlit antigo foi aposentado.

```bash
# console atual: SPA servida pela app (ou dev com hot reload)
cd plataforma-web && npm run dev    # 5173; ou abra http://localhost:8080
```

As fontes de dados já existem: Postgres (tabela `webhook`), `/actuator/prometheus` (métricas) e a API do Kafka (DLT, offsets). É a evolução natural do que já está neste PC.

## 7. Referências

- `docs/HANDOFF.md` — estado atual, decisões e armadilhas.
- `docs/COMANDOS.md` — receitas de terminal por tema (Kafka, banco, k8s, Jenkins).
- `docs/ESTUDOS.md` — conceitos praticados, comparações entre ferramentas e respostas-chave.
- `scripts/cenarios.sh`, `scripts/painel.py`, `scripts/simular-carga.py`, `scripts/testar-webhooks.sh`.
