# webhooks

Receptor de webhooks em Spring Boot que valida assinatura HMAC-SHA256 (a v2 cobre headers e timestamp), publica no Kafka confirmando a entrega antes do 202 e processa os eventos de forma idempotente gravando o resultado no PostgreSQL.

Projeto de **estudo prático** (não é um produto): centraliza estudos de ferramentas de backend — Kafka, Spring Boot, PostgreSQL, Kubernetes (k3d), CI/CD (Jenkins) e observabilidade (Micrometer/Prometheus) — reimplementando com Kafka um sistema que nasceu no legado como "tabela como fila + daemon".

## Como funciona

1. `POST /webhooks` recebe `X-Signature`, `X-Empresa`, `X-Erp`, `X-Evento`, opcionais `X-Timestamp`/`X-Signature-Version` (default v1) e o body JSON.
2. `ServicoRecebimento` resolve o segredo, confere o HMAC em tempo constante (v2 = HMAC de `empresa/erp/evento/timestamp/body`, com timestamp dentro da janela anti-replay; v1 = só o body, aceita durante a migração), espera o ack do Kafka e publica com a chave `empresa_erp_evento` (mesma chave → mesma partição → ordem por chave). Falha ou timeout na publicação → **503** para o ERP reenviar.
3. `WebhookListener` (`@KafkaListener`, grupo `processador-webhooks`) chama `ProcessadorWebhook`, que registra o evento no Postgres (`webhook`) e despacha o efeito de domínio (`DespachanteEventos` → handler por evento).
4. Idempotência em duas camadas: `UNIQUE (kafka_particao, kafka_offset)` contra reentrega técnica e `hash_body` + status 3 contra duplicado de negócio (vira status 5).
5. Falha → retry bloqueante com backoff → DLQ `webhooks-dlt` → status 4 com `tentativas`, gravado em transação `REQUIRES_NEW`.

Status do evento (igual ao sistema legado): **1** pendente, **2** iniciado, **3** sucesso, **4** erro, **5** cancelado/duplicado. Nada é apagado; request e response ficam na tabela.

## Stack

- Java 21 + Spring Boot 4.2 (`webmvc`, `kafka`, `jdbc`, `security`, `validation`, `actuator`, Flyway)
- PostgreSQL 16 (Flyway versiona o schema) e Apache Kafka 3.9 (KRaft)
- Micrometer + Prometheus, springdoc/OpenAPI
- SPA de console em React + TypeScript + Vite (`plataforma-web/`)
- Docker Compose (infra local), k3d/Kubernetes, Jenkins

## Estrutura

```
.
├── AGENTS.md / CLAUDE.md        instruções para agentes de IA
├── docs/                       HANDOFF, ESTUDOS, COMANDOS, PLAYBOOK e planos
├── docker-compose.yml          Kafka + Postgres para desenvolvimento local
├── scripts/                    testar-webhooks.sh, cenarios.sh, simulador e painel
├── src/main/java/dev/bruno/webhookreceiver/
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/           migrações Flyway (V1..V5)
├── src/test/java/              testes JUnit/Mockito e de integração
├── plataforma-web/             console (SPA React + TS)
├── k8s/                        manifests (Deployment, Service, probes, HPA, ConfigMap/Secret)
├── Jenkinsfile                 pipeline declarativo (testes + scans de segurança → imagem → deploy no k3d → smoke test)
└── ci/                         JCasC do Jenkins local e pipeline equivalente do Bitbucket
```

## Como rodar

Pré-requisitos: Java 21, Docker (com o usuário no grupo `docker`) e, para o front, Node.js.

```bash
# 1) infraestrutura (Kafka em 9092, Postgres em 5433)
docker compose up -d
docker compose ps

# 2) testes
./mvnw test
# (estoque/usuarios/transacoes precisam do Postgres no ar)

# 3) aplicação (em outro terminal)
./mvnw spring-boot:run

# 4) cenários de teste ponta a ponta
./scripts/testar-webhooks.sh

# 5) console (SPA) em modo dev
cd plataforma-web && npm install && npm run dev   # http://localhost:5173
```

Com a SPA buildada, o backend pode servi-la: `cd plataforma-web && npm run build`, depois `./mvnw -Pweb spring-boot:run` em `http://localhost:8080`.

### Configuração

| Variável | Padrão | Uso |
|---|---|---|
| `WEBHOOK_SEGREDO` | `troque-isto` | Segredo HMAC global (só para estudo local) |
| `WEBHOOK_EXIGIR_INTEGRACAO` | `false` | Exige segredo próprio da integração empresa/ERP |
| `WEBHOOK_ASSINATURA_ACEITAR_V1` | `true` | Aceita a assinatura legada (só body) enquanto as integrações migram para a v2 |
| `WEBHOOK_ASSINATURA_JANELA_SEGUNDOS` | `300` | Tolerância do `X-Timestamp` da v2 (anti-replay) |
| `WEBHOOK_PUBLICACAO_TIMEOUT_MS` | `5000` | Quanto o 202 espera o ack do Kafka antes de responder 503 |
| `WEBHOOK_VENDAS_EXIGIR_CLIENTE_FINAL` | `false` | Modo estrito de cliente final no evento VENDAS |
| `CONSOLE_ADMIN_SENHA` | `admin123` | Senha do seed inicial (só com a tabela `usuario` vazia) |
| `CONSOLE_OPERADOR_SENHA` | `operador123` | Senha do seed inicial do operador |

Nunca commite segredo real: em produção use variável de ambiente/cofre (`WEBHOOK_SEGREDO`), nunca o padrão de desenvolvimento.

## Documentação

- `docs/HANDOFF.md` — estado atual, decisões de desenho e próximo passo (comece por aqui).
- `docs/ESTUDOS.md` — conceitos praticados e respostas curtas para explicar cada decisão.
- `docs/COMANDOS.md` — receitas de terminal (Kafka, banco, métricas, plataforma).
- `docs/PLAYBOOK.md` — visão do ambiente e do mapa estudo x produção.
- `docs/PLANO-*.md` — planos de trabalho versionados por assunto.
