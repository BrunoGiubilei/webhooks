# HANDOFF — estado do projeto e como continuar

Última atualização: 10/12/2026. Leia também `AGENTS.md` (como ajudar) e `docs/ESTUDOS.md` (conceitos e anotações de estudo).

## Resumo em 5 linhas

1. Receptor de webhooks Spring Boot: valida HMAC-SHA256 e publica no Kafka com chave `empresa_erp_evento`. A assinatura v2 cobre empresa/ERP/evento/timestamp/body; a v1 (só body) segue aceita durante a migração (`webhook.assinatura.aceitar-v1`).
2. Consumidor Kafka (`@KafkaListener`, grupo `processador-webhooks`) chama `ProcessadorWebhook`, que registra o evento no Postgres na mesma transação.
3. Idempotência em duas camadas: `UNIQUE (kafka_particao, kafka_offset)` contra reentrega técnica; `hash_body` + status 3 contra duplicado de negócio (vira status 5).
4. Testes: 112 no total (controller, contexto, `ServicoRecebimento`, processador, estoque/eventos/usuários com Postgres, métricas, API do console, tratamento de erros, transações, proxy de métricas e fallback da SPA). No front: 35 do Vitest e 16 do Playwright. `ExemploTransacaoTest`, `ProcessadorEstoqueTest`, `ProcessadorEventosTest` e `UsuarioRepositorioTest` precisam do Postgres no ar.
5. Falha vira retry bloqueante com backoff, depois DLQ (`webhooks-dlt`) e status 4 com `tentativas`. Config tipada e validada em `WebhookProperties`. Observabilidade: counter de negócio + lag lido no broker + gauge de status. Kubernetes no k3d implementado (Deployment, Service, probes, HPA, ConfigMap/Secret) e validado com `port-forward` + `testar-webhooks.sh` (15/15). CI/CD validado com Jenkins local: pipeline declarativo fez deploy real no k3d. **Próximo passo: item 5 (playbook final de perguntas e respostas).**

## Plano geral e andamento

- [x] **Ambiente:** Java 21, Docker, LazyVim/jdtls, Kafka no compose (heap limitado).
- [x] **Base:** controller com HMAC publicando no Kafka, listener, `testar-webhooks.sh` (6 cenários OK).
- [x] **Experimento at-least-once:** consumidor morto com `kill -9` no meio do processamento -> `LAG=1` -> mesma mensagem reentregue com o mesmo offset (partição 0, offset 13) -> `LAG=0`. Concluído e entendido.
- [x] **Item 1 — JUnit + Mockito:** segredo do controller via `@Value("${webhook.segredo}")`; 3 testes (assinatura válida publica com a chave composta e retorna 202; assinatura inválida retorna 401 e `verifyNoInteractions(kafka)`; body adulterado retorna 401). Passando.
- [x] **Item 2 — Postgres + consumidor idempotente:** Postgres 16 no compose (porta host **5433**), tabela `webhook`, `ProcessadorWebhook`. Validado com reset de offsets (`--to-earliest`): tabela ficou com 38 linhas (35 status 3, 3 status 5) e a contagem **não mudou** após o segundo reprocessamento do tópico inteiro.
- [x] **Item 3 — Retry + DLQ + status 4:** `DefaultErrorHandler` com `FixedBackOff(1000ms, 2)` (3 execuções, bloqueante = preserva a ordem por chave); esgotado, `DeadLetterPublishingRecoverer` publica em **`webhooks-dlt`** (sufixo `-dlt` da Spring Kafka 4.x) e `RegistradorFalha` grava status 4 em `REQUIRES_NEW`. Validado: 3 tentativas no log, mensagem na DLT com headers `kafka_dlt-original-*`, linha status 4 com `tentativas = 3`, LAG 0 (offset confirmado), nenhuma linha status 2/3 do evento com falha (rollback provado).
- [ ] **Item 4 — Estudar (EM ANDAMENTO):** SQL já praticado no banco (300k linhas de estudo): `EXPLAIN (ANALYZE, BUFFERS)`, Seq/Index/Index Only Scan, índice parcial x completo, índice *covering* com `INCLUDE`, `VACUUM`/visibility map, CTE + `FILTER`, window function x `DISTINCT ON`, `FOR UPDATE SKIP LOCKED`. **Spring Boot a fundo: feito** — `@ConfigurationProperties` tipado + Bean Validation (erro de binding derruba o boot), Actuator com `health` (`db`, `diskSpace`, `ssl`, `livenessState`, `readinessState`), `show-details` movido para o perfil `local`, e prova por teste do proxy de `@Transactional` (auto-invocação, `REQUIRES_NEW`, checked x `rollbackFor`). **Datadog/observabilidade: feito** — Micrometer + `/actuator/prometheus` no perfil local, counter de negócio `webhook.eventos{resultado}`, simulador de carga (`scripts/simular-carga.py`) e painel Streamlit (`scripts/painel.py`) que deriva taxa do counter e plota gauge. **Segunda rodada (03/12):** gauge de lag lido **no broker** (`MetricasKafka`: `webhook.lag.broker{partition}` + `webhook_lag_broker_mensagens`, porque o `records-lag-max` do cliente congela no retry), gauge `webhook.status{status}` (`MetricasStatus`, `GROUP BY status` a cada 5 s) para confrontar counter x banco, painel com lag broker x cliente e gráfico de consistência, e `scripts/cenarios.sh` terminando cada cenário com conferências `OK/FALHOU` (sai 1 se falhar). Os 5 cenários passaram em 03/12. **Kubernetes (07/12): feito** — imagem Docker em camadas, manifests em `k8s/` (ConfigMap, Secret, Service ClusterIP, Deployment com probes/rolling update/securityContext/shutdown gracioso, HPA 1–5), app rodando no cluster k3d `webhooks` e testada com `kubectl port-forward` + `testar-webhooks.sh` (15/15). **HPA validado em 07/12:** metrics-server instalado com `--kubelet-insecure-tls`, escala 1→5 sob carga (100 req/s) e volta a 1 após a janela de estabilização; com 5 pods só 3 recebem partição (2 ociosos). Painel Streamlit lendo o Prometheus da app no cluster via `port-forward`. **CI/CD (07/12): feito** — Jenkins local em Docker (`ci/jenkins.yaml` via JCasC), `Jenkinsfile` declarativo rodando de verdade: testes → pacote → imagem `webhook-receiver:<commit>` → `k3d image import` → `kubectl set image` + `rollout status` → smoke test (15/15). Deployment confirmado na imagem do commit. `ci/bitbucket-pipelines.yml` escrito como equivalente; Spinnaker estudado conceitualmente.
- [x] **Item 5 — Playbook final:** `docs/ESTUDOS.md` consolidado (conceito -> prática -> resposta curta, incluindo Kafka, idempotência, Postgres, Flyway, segurança, Spring Boot, observabilidade, GCP, Kubernetes, CI/CD e o playbook relâmpago).
- [x] **Tratamento de erros legível (08/12):** `MensagemErro` classifica a exceção do consumidor (descendo a cadeia de causas do embrulho do Spring Kafka) em `PAYLOAD_INVALIDO`/`CLIENTE_DESCONHECIDO`/`REGRA_DE_NEGOCIO`/`CONFLITO_DE_DADOS`/`FALHA_SIMULADA`/`ERRO_INTERNO` para a coluna `response` do status 4, e a exceção completa vai para o log; `TratadorErros` ganhou catch-all (toda resposta HTTP vira `ErroApi`), 409 para unique/FK e 400 para JSON/tipo/parâmetro inválido; `server.error.include-message/stacktrace` explícitos em `never`; DLT e validadores de JSON pararam de repassar a mensagem crua do Kafka/Jackson. Testes: `MensagemErroTest` (6) e `TratadorErrosTest` (5).
- **Endurecimento (10/12):** plano em `docs/PLANO-ENDURECIMENTO.md` (origem: revisão de segurança de outro agente). **Fases A e B feitas:** (A) assinatura HMAC v2 cobre `empresa/erp/evento/timestamp/body` (headers `X-Signature-Version: v2` + `X-Timestamp`), janela anti-replay (`webhook.assinatura.janela-segundos`, padrão 300 s) e v1 aceita por `aceitar-v1` enquanto as integrações migram; (B) `ServicoRecebimento.publicar` espera o ack do Kafka (`webhook.publicacao.timeout-ms`, padrão 5 s) antes do 202 e responde 503 quando falha/estoura (ao vivo: 202 normal, 503 em ~5 s com Kafka parado, 202 quando volta). Fase C (Trivy/Semgrep/gitleaks no pipeline) pendente.
- Opcional/melhorias já discutidas: teste de `ProcessadorWebhook` (Mockito com `JdbcTemplate` ou Testcontainers); `@WebMvcTest` para o 400 de header ausente; atraso do listener por propriedade (`webhook.atraso-ms`) em vez de `Thread.sleep` comentado; padrão **outbox** quando houver dual write.

## Decisões de desenho (e por quê)

| Decisão | Por quê (explicação para defender a escolha) |
|---|---|
| Chave Kafka = `empresa_erp_evento` | Mesma chave -> mesma partição -> ordem garantida por chave. Equivale ao `fifo_empresa_erp_evento` do sistema legado. |
| Headers `empresa`/`erp`/`evento` além da chave | A chave continua decidindo a partição (ordem), mas `split("_")` quebra com "_" no nome. O header carrega o valor exato; mensagem antiga (sem header) cai no split. |
| Assinatura v2 cobre empresa/ERP/evento/timestamp/body | O HMAC só do body autenticava o conteúdo, não o roteamento: quem capturava a requisição trocava `X-Evento` (ou empresa/ERP no modo de segredo global) e a dedup tratava como evento novo. Incluir os identificadores + timestamp fecha troca de header e replay; a v1 segue aceita (`aceitar-v1`) para migrar sem quebrar o ERP, e o timestamp fora da janela responde 401 igual a assinatura errada (não vaza qual falhou). |
| Esperar o ack do Kafka antes do 202 | 202 é promessa de que o evento foi aceito; se o `send` falha assíncrono e ninguém observa o future, o evento some e o ERP não reenvia. Com `acks=all` + idempotência, o future completado prova a persistência no broker; falha/timeout vira 503 e o reenvio é seguro porque o consumidor é idempotente. Preço: a request bloqueia até o ack (timeout configurável) e, se o timeout estourar com o envio completando depois, o ERP duplica (absorvido pela unique de partição/offset). |
| Efeito de domínio via `ProcessadorEvento` + `DespachanteEventos` | Um handler por evento (mapa código -> bean). Evento sem handler não é erro nem vai para a DLT: registra "sem regra de dominio" e segue. `VENDAS` entra depois sem tocar no processador. |
| `SELECT ... FOR UPDATE` no saldo | A ordem do Kafka é por chave; dois eventos do mesmo produto podem vir de partições diferentes. O lock na linha de `estoque` serializa, e saldo + ledger mudam na mesma transação. |
| Ledger imutável + saldo materializado | O saldo é cache para leitura rápida; cada linha do ledger explica a mudança (saldo anterior -> novo) e permite reconciliar com `SUM`. |
| `PayloadInvalidoException` não-retentável | O mesmo body falha de novo: retry só atrasa a DLT. O evento fica auditável e volta pelo reprocessamento depois de corrigir o cadastro (produto cadastrado -> reprocessar deu status 3). |
| Usuários no banco com BCrypt | Hash de mão única (salt + custo): vazamento do banco não expõe a senha. Seed só com a tabela vazia, senha de env e hash em runtime. Contraste: segredo HMAC é reversível (a app precisa do original); senha nunca. |
| Duplicado de negócio no handler (`EventoDuplicadoException` -> status 5) | A dedup por hash só pega body idêntico; o mesmo pedido pode voltar com body diferente. O handler detecta antes de escrever e o processor grava status 5, sem retry nem DLT. A unique `(empresa_id, numero)` é a defesa final na corrida. |
| Itens multi-evento agrupados e travados por `produto_id` | O ledger tem unique por (webhook, produto, depósito), então itens repetidos do mesmo produto viram um movimento somado. Travar em ordem de produto_id evita deadlock entre duas notas/pedidos concorrentes. |
| Tópico `webhooks` com 3 partições | Escala horizontal: até 3 consumidores do mesmo grupo dividem as partições. Chaves diferentes processam em paralelo. |
| Consumer group `processador-webhooks` | Consumidores do mesmo grupo dividem a carga; grupos diferentes leem o mesmo fluxo (ex.: um grupo de auditoria). Não é "um consumidor por chave". |
| Offset só confirma após o listener terminar | Garante at-least-once: se o processo morre, a mensagem volta. Preço: pode duplicar -> consumidor idempotente. |
| Idempotência por `UNIQUE (kafka_particao, kafka_offset)` + `ON CONFLICT DO NOTHING` | Identidade técnica da mensagem no Kafka. Reentrega não cria linha nova. |
| Duplicado de negócio por `hash_body` + `status = 3` | O ERP pode reenviar o mesmo evento (offsets diferentes). A linha nova é gravada como **status 5**, nada é apagado (auditoria). Só conta como duplicado se o anterior teve **sucesso**: se deu erro, o reenvio é legítimo. |
| Registro + processamento na mesma transação (`@Transactional`) | Se algo falha, o insert some junto (rollback) e o Kafka reentrega. Atomicidade real porque o efeito colateral também é no banco. |
| Tabela passa de "fila" (sistema legado) para "registro + controle de idempotência" | Kafka cuida do transporte (buffer, ordem, entrega, escala); o banco cuida do estado: status por mensagem, auditoria, reprocessamento seletivo, base do dashboard. |
| `ProcessadorWebhook` separado do listener | Transação por proxy do Spring fica num `@Service`; regra de negócio testável com Mockito. |
| Índice parcial `WHERE status IN (1, 4)` | Mantém o índice pequeno (a maioria das linhas fica em 3 ou 5). |
| Retry **bloqueante** (`DefaultErrorHandler` + `FixedBackOff`) | Preserva a ordem por chave (partição espera), que é requisito do domínio. Contraponto: head-of-line blocking — uma mensagem ruim atrasa as outras da mesma partição. |
| DLQ `webhooks-dlt` com `DeadLetterPublishingRecoverer` | Mensagem envenenada não trava a partição para sempre nem é descartada; mantém chave e headers de origem para reprocessar. |
| `commitRecovered(true)` | Offset só é confirmado **depois** que a DLT aceitou a mensagem. Sem isso (default `false`) a mensagem volta e a recuperação repete. |
| Status 4 gravado no recoverer com `REQUIRES_NEW` | A transação original deu rollback, então a linha não existe mais: o registro é um commit próprio, fora da transação morta. Método em bean separado (proxy). Se fosse no `catch` do processador, a transação externa ainda seguraria o lock da unique e o INSERT travaria. |
| Publicar na DLT **antes** de gravar status 4 | Se o banco falhar, a mensagem já está na DLT; prefiro duplicar na DLT a perder o evento. |
| `@ConfigurationProperties` (record validado) no lugar de `@Value` | Binding tipado e imutável, relaxed binding (`WEBHOOK_RETRY_MAX_TENTATIVAS` -> `retry.max-tentativas`) e config inválida derruba o **boot**, não o processamento. `@Value` só para valor solto/SpEL. |
| Detalhe do health só no perfil `local` | `show-details: always` expõe nome de banco e topologia; em produção fica `never` ou `when-authorized`. Precedência: linha de comando > env var > `application-{perfil}.yml` > `application.yml`. |
| Não usar Actuator como health do consumidor | O Spring Boot **não tem** `KafkaHealthIndicator` (conferido nos jars 4.2.0). `/actuator/health` fica `UP` com o broker parado — provado com `docker compose stop kafka`. Consumidor se monitora por LAG, tamanho da DLT, status 4 e taxa de erro. |
| `@Transactional` provado por teste (`transacao/ExemploTransacaoTest`) | Auto-invocação não passa pelo proxy (`REQUIRES_NEW` ignorado); chamada de outro bean suspende a transação de fora; exceção checked comita sem `rollbackFor`. É a explicação de por que o status 4 é gravado em bean separado. |
| Métrica registrada **depois** do commit (`ResultadoWebhook` devolvido pelo processador) | Counter incrementado dentro da transação conta evento que sofreu rollback. Quem conta é o listener (transação já comitou) e o recoverer (após o `REQUIRES_NEW`). |
| Erro classificado no `response`, detalhe no log | Quem opera o console precisa saber o que aconteceu e o que fazer; nome de classe Java, SQL e stack trace são detalhe técnico (e vazamento) que pertence ao log. A classificação desce a cadeia de causas porque o Spring Kafka embrulha a exceção real em `ListenerExecutionFailedException`. |
| Catch-all no `TratadorErros` | Sem ele, exceção não mapeada cai na página de erro padrão do Spring (JSON genérico ou, com `include-message`, a mensagem crua). O catch-all garante `ErroApi` em toda resposta e preserva o status de `ErrorResponse` (404/405/415). |
| Tag só com `resultado`/`status`, nunca `empresa` | Cardinalidade: cada tag vira série nova e é cobrada. Empresa fica para log/dashboard de negócio. |
| Métricas de infraestrutura x de negócio | Micrometer já entrega lag, rebalance e latência HTTP; `webhook.eventos` só a aplicação sabe. O painel deriva taxa do counter (cumulativo) e plota o gauge direto (instantâneo). |
| LAG calculado **no broker** (`MetricasKafka`) | `records-lag-max` do cliente é atualizado no fetch e **congela** quando o consumidor está no backoff do retry, no rebalance ou com poll lento. `log-end-offset − offset commitado` via `AdminClient` continua subindo. Custo: um `AdminClient` + 3 chamadas a cada 5 s. |
| Gauge `webhook.status{status}` + gráfico de consistência | Counter diz o que a app contou; gauge diz o que o banco tem. Plotados na mesma unidade (Δ/Δt) devem andar colados — divergência pega métrica registrada dentro de transação que sofreu rollback. Custo: `GROUP BY status` a cada 5 s (barato com índice; seria caro em tabela de centenas de milhões). |
| Cenário só termina com conferência (`OK/FALHOU` + exit 1) | Script que "passa" imprimindo números não prova nada: sem asserção, um LAG que nunca drenou parece sucesso. Aqui cada cenário afirma o que promete (lag subiu/drenou, status 4/5 cresceram, DLT ganhou mensagem, counter ≈ banco). |
| Reset de offset `--to-latest` para descartar backlog de teste | Só é aceitável quando o dado pendente é descartável (carga sintética). Em produção isso viola at-least-once: o certo é drenar ou reprocessar a DLT. Foi usado em 03/12 para não gastar ~13 min reprocessando 9.844 mensagens de teste. |
| Shutdown gracioso (`server.shutdown: graceful`, `timeout-per-shutdown-phase: 25s`) + `preStop: sleep 5` + `terminationGracePeriodSeconds: 40` | No SIGTERM o Spring para de aceitar requests, o listener termina a mensagem corrente e sai do grupo antes do kill. O `preStop` cobre a janela em que o pod já saiu do endpoints mas o kube-proxy ainda roteia; a soma 5 + 25 tem que caber nos 40. Sem isso, cada rolling update dispara rebalance e reprocessa mensagens em voo — o preço do at-least-once. |
| Probes separadas: startup, liveness e readiness | `startup` dá até 60 s para a JVM subir sem o liveness matar; `liveness` reinicia se travar e **não** olha dependência externa (senão Kafka fora derruba todos os pods em cascata); `readiness` tira do Service sem matar o pod. Nenhuma delas detecta Kafka/Postgres: o consumidor se monitora por LAG e status. |
| `requests` de CPU sem `limits` de CPU | `request` é o que o scheduler reserva e a base do percentual do HPA; limite de CPU vira throttling e piora o p99. Limite de **memória** existe porque a JVM lê o cgroup (`MaxRAMPercentage`) e porque estourar deve virar `OOMKilled` no pod, não derrubar o nó. |
| HPA `maxReplicas: 5` com 3 partições | De propósito: mostra o teto do consumidor Kafka (no máximo uma partição por instância). Os pods 4 e 5 sobem por CPU e ficam ociosos. |
| `host.k3d.internal` no `NodeHosts` do CoreDNS | Esta versão do k3d não injetou a entrada, e o Kafka anuncia `host.k3d.internal:29092` no advertised listener: o cliente precisa resolver tanto o bootstrap quanto o metadata. Alternativa mais portátil seria `hostAliases` no pod; em cluster real seria o DNS do Service. |
| Imagem buildada fora (`./mvnw package` + `docker build`) | Mesma separação do pipeline: Maven resolve dependências com cache em `~/.m2`, Docker só empacota o jar em camadas (dependencies muda raramente; application a cada commit). A imagem final não carrega Maven nem o fonte. |
| Tag da imagem = commit curto, não `latest` | O pod conta qual commit está rodando (`kubectl describe`), rollback é trocar a tag, e `IfNotPresent` com tag fixa não reaproveita imagem velha por engano. `latest` esconde a versão. |
| Deploy por parâmetro `DEPLOY` + `not { changeRequest() }` | No Pipeline job simples o `GIT_BRANCH` nem sempre é preenchido, então `when { branch 'main' }` pulava o deploy. Parâmetro é explícito e permite rodar o build sem publicar; em Multibranch Pipeline o `when { branch }` seria o certo. |
| Smoke test no pipeline via `port-forward` | Prova que a versão publicada responde de verdade (assinatura válida/inválida, header ausente, rajada), não só que o pod ficou Ready. O `trap` mata o port-forward mesmo se o script falhar. |

Significado dos status (igual ao sistema legado): **1** pendente, **2** iniciado, **3** sucesso, **4** erro, **5** cancelado (duplicado). Nada é apagado; request e response ficam na tabela.

## Esquema do banco (Flyway, `src/main/resources/db/migration/`)

- `V1__schema_inicial.sql`: o schema que existia antes (era `db/init/01-webhook.sql` + `02-cliente.sql`).
  Em banco existente, `baseline-on-migrate` + `baseline-version=1` marcam a V1 como aplicada sem executar.
- `V2__modelo_erp.sql`: cadastros (`empresa`, `erp`, `evento`), `cliente` com FK (renomeada para
  `integracao` na V4), usuários (`perfil`, `usuario`, `usuario_perfil`), `deposito`, `produto`,
  `estoque` e `movimentacao_estoque` + backfill dos textos antigos + seeds.
- `V3__pedido_venda.sql`: `pedido` + `item_pedido` (numero do pedido unico por empresa,
  `item_pedido` aponta para a linha do ledger que explica a baixa).
- `V4__integracao.sql`: renomeia `cliente` -> `integracao` (tabela, constraints e sequence), porque
  a tabela e a credencial do par empresa/ERP, nao o cliente final do pedido. Nunca editar uma
  migracao aplicada: correcao vira migracao nova.
- `V5__cliente_final.sql`: cadastro do cliente final por empresa (`documento` CPF/CNPJ unico,
  `status` PROVISORIO/ATIVO/INATIVO, `cliente_externo_id`) e `pedido.cliente_id` como FK;
  `pedido.cliente` continua o snapshot textual recebido do ERP.

A tabela `webhook` continua a mesma (inbox/auditoria):

```sql
CREATE TABLE webhook (
    id              BIGSERIAL PRIMARY KEY,
    empresa         TEXT        NOT NULL,
    erp             TEXT        NOT NULL,
    evento          TEXT        NOT NULL,
    hash_body       CHAR(64)    NOT NULL,
    request         TEXT        NOT NULL,
    response        TEXT,
    status          SMALLINT    NOT NULL DEFAULT 1 CHECK (status BETWEEN 1 AND 5),
    tentativas      INT         NOT NULL DEFAULT 0,
    agendado_para   TIMESTAMPTZ NOT NULL DEFAULT now(),
    kafka_particao  INT         NOT NULL,
    kafka_offset    BIGINT      NOT NULL,
    criado_em       TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_webhook_kafka UNIQUE (kafka_particao, kafka_offset)
);
CREATE INDEX ix_webhook_dedup ON webhook (empresa, erp, evento, hash_body);
CREATE INDEX ix_webhook_fila  ON webhook (agendado_para) WHERE status IN (1, 4);
```

O schema é do Flyway: para recriar do zero, `docker compose down -v postgres` (apaga os dados) e subir de novo (a app aplica V1..V3).

## Fluxo do código hoje

1. `POST /webhooks` com headers `X-Signature`, `X-Empresa`, `X-Erp`, `X-Evento`, opcionais `X-Timestamp`/`X-Signature-Version` (default v1) e body JSON.
2. `WebhookController.receber` delega ao `ServicoRecebimento.receber`: resolve o segredo (`SegredoService`; integração ativa tem precedência, senão o global enquanto `webhook.exigir-integracao=false`), monta a assinatura esperada (v2 = HMAC de empresa/erp/evento/timestamp/body com timestamp dentro da janela; v1 = HMAC só do body, só se `aceitar-v1`), compara com `MessageDigest.isEqual` (tempo constante) e publica um `ProducerRecord` com a chave `empresa_erp_evento` + headers `empresa`/`erp`/`evento`. Inválida -> 401 sem tocar no Kafka. Válida -> espera o ack do Kafka e responde 202 (falha/timeout na publicação -> 503). Header ausente -> 400 (resolvido pelo Spring MVC). O mesmo serviço atende `POST /api/webhooks` (autenticado): `enviar` resolve o segredo e assina no servidor, então o console nunca precisa conhecê-lo.
3. `WebhookListener.receber` (`@KafkaListener(topics = "webhooks")`) lê `IdentificacaoEvento` dos headers (fallback: `split("_", 3)` da chave), imprime e chama `ProcessadorWebhook.processar(empresa, erp, evento, partição, offset, body)`.
4. `ProcessadorWebhook.processar` (`@Transactional`): calcula SHA-256 do body; verifica se já existe linha com mesmo (empresa, erp, evento, hash) e status 3 -> status inicial 5, senão 2; faz `INSERT ... ON CONFLICT (kafka_particao, kafka_offset) DO NOTHING RETURNING id`; se não retornou id = reentrega, loga e sai; se status 5, loga e sai; se o body contém `"falhar":true`, lança `IllegalStateException("falha simulada")`; senão chama `DespachanteEventos` (handler do evento, ex.: `ProcessadorEstoque`) e grava `status = 3, response = <resumo>`.
5. Falha em qualquer ponto -> rollback. O `DefaultErrorHandler` (bean em `KafkaConfig`) repete **bloqueando a partição**: 3 execuções com 1 s entre elas (`webhook.retry.*`) — exceto `PayloadInvalidoException`, marcada como não-retentável (vai direto para a DLT com `tentativas = 1`). Esgotado, publica a mensagem em `webhooks-dlt` (mesma chave + headers `kafka_dlt-original-*`) e chama `RegistradorFalha.registrar`, que grava status 4 com a exceção em `response`, em transação `REQUIRES_NEW` (a original morreu no rollback).

Conexão: `spring.datasource.url = jdbc:postgresql://localhost:5433/webhooks` (usuário/senha `webhooks`, só estudo local). Dependências principais: spring-kafka, webmvc, jdbc, security, validation, actuator, Flyway (+ `flyway-database-postgresql`), driver `postgresql` e os starters de teste.

## PRÓXIMO PASSO

Plano de estudo, modelo ERP vivo e a nova plataforma web (`docs/PLANO-PLATAFORMA-WEB.md`, fases 0–7) completos em 08/12. Próximo passo natural: publicar no k3d pelo Jenkins (`DEPLOY` marcado), abrir a SPA em `http://localhost:8080` e operar o sistema por ela. Refinamentos opcionais já mapeados: code splitting por rota no front (o Recharts inflou o bundle para ~860 KB), rodar o Playwright no CI e aposentar de vez o `painel.py` quando o painel da SPA cobrir todos os gráficos.

## Como retomar em um chat novo (checklist de 2 minutos)

> Visão completa do ambiente, do mapa estudo x produção e do próximo projeto de plataforma: `docs/PLAYBOOK.md`.

```bash
cd ~/estudo/webhooks
git log --oneline -10 && git status        # deve estar limpo
docker compose up -d && docker compose ps  # kafka e postgres no ar
kubectl get pods -l app=webhook-receiver    # app no cluster k3d (se estiver usando)
./mvnw test                                # 112 testes; estoque/usuarios/transacoes precisam do Postgres no ar
./mvnw spring-boot:run                     # em outro terminal: ./scripts/testar-webhooks.sh
cd plataforma-web && npm run dev           # SPA em dev na 5173 (ou abra http://localhost:8080 com a app no ar)
```

Se o agente não tiver acesso à pasta, peça ao Bruno para colar: `pom.xml`, `application.yml`, `docker-compose.yml`, `ProcessadorWebhook.java`, `WebhookListener.java`, `KafkaConfig.java`.

## Plataforma de integração (projeto paralelo)

- **07/12:** console Streamlit multipagina (depois com API Spring Boot, Basic/perfis e segredo por integração) para operar o sistema sem curl.
- **08/12:** o console virou uma SPA React+TS (`plataforma-web/`) mantendo a API Spring Boot; o Streamlit antigo (`scripts/plataforma/`) foi **aposentado** depois que todas as 11 rotas ganharam equivalente testado na SPA (16 e2e com Playwright). `scripts/painel.py` e `scripts/simular-carga.py` continuam como laboratório (dependências em `scripts/requirements.txt`).
- **09/12:** "Gerar eventos" remodelado em abas: envio único, **cenário multi-evento** (várias linhas, cada uma com evento + body, disparadas em paralelo com `Promise.all` ou em sequência) e simulação de carga. Exemplos de body por evento sempre válidos (ESTOQUE/NOTA_FISCAL/VENDAS com identificadores únicos; VENDAS com CPF válido) e resultado por linha (202/erro + ms) + resumo do cenário. Novos testes: `exemplos.test.ts` e `cenario.test.ts`.
- **09/12:** `scripts/jenkins.sh` automatiza o Jenkins local (`start|stop|status|build|deploy|logs`): configura o `safe.directory` a cada start, faz preflight antes do deploy (git limpo, Postgres 5433/Kafka 9092 no ar, 8080 livre, deployment com pelo menos 1 réplica) e acompanha o console até o resultado.
- Comandos: `docs/COMANDOS.md`, seção "Plataforma (SPA + API)". `scripts/plataforma.sh {start|stop|status}` gerencia o ambiente inteiro (PIDs/logs em `.run/`).
- **Plano da nova plataforma:** `docs/PLANO-PLATAFORMA-WEB.md` (fases 0–7 concluídas: OpenAPI, SPA, leitura, escrita, métricas, testes/CI, SPA embutida no jar pelo `-Pweb` e aposentadoria do Streamlit antigo).

## Modelo ERP vivo (plano em `docs/PLANO-MODELO-ERP-VIVO.md`)

- **Fase 1 (08/12): feita** — `ServicoRecebimento` (resolve o segredo, confere/gera HMAC e publica no Kafka) extraído do `WebhookController`; `POST /api/webhooks` autenticado recebe `{empresa, erp, evento, body}` e assina no servidor; o console e o `SimulacaoServico` usam o mesmo caminho (o console não conhece mais `WEBHOOK_SEGREDO`). Testes: `./mvnw test` 37/37 e `teste_smoke.py` 7/7.
- **Fase 2 (08/12): feita** — Flyway com `spring-boot-starter-flyway` + `flyway-database-postgresql`; `V1` documenta o schema antigo e `V2` cria o modelo ERP com backfill e seeds; `db/init` removido do repo e do `docker-compose.yml`. Banco de dev migrado com baseline 1 + V2 (2 integrações preservadas, então chamadas `cliente`; 5628 webhooks intactos). Próxima: fase 3 (catálogos e administração).
- **Fase 3 (08/12): feita** — API `/api/cadastros/{empresas,erps,eventos,depositos}` (leitura autenticada, escrita ADMIN) e página "Cadastros" no console; criar empresa cria o depósito `01 - Principal` na mesma transação; "Gerar eventos" trava o evento no catálogo ativo; Integrações usa seletores de empresa/ERP e o segredo pode ser gerado pela API (mostrado uma vez).
- **Fase 4 (08/12): feita** — producer publica `ProducerRecord` com headers `empresa`/`erp`/`evento` (chave continua `empresa_erp_evento` para a partição); `IdentificacaoEvento` lê os headers com fallback para `split("_", 3)` (backlog antigo); `ProcessadorWebhook` e `RegistradorFalha` recebem os três valores prontos; a DLT ao reprocessar preserva os headers originais (sem os `kafka_dlt-*`).
- **Fase 5 (08/12): feita** — `ProcessadorEvento` + `DespachanteEventos` + `ProcessadorEstoque` (valida payload, resolve produto/depósito da empresa, `INSERT ... ON CONFLICT` no estoque, `SELECT ... FOR UPDATE`, ledger, saldo e flag de negativo); `PayloadInvalidoException` é não-retentável (DLT direto, `tentativas = 1`); API de produtos e consulta de estoque; telas Produtos (ADMIN) e Estoque; body ESTOQUE no Gerar eventos.
- **Fase 6 (08/12): feita** — `UsuarioRepositorio` + `UsuarioServico` + `UsuarioDetalhesService` (login lê `usuario` do banco), seed de admin/operador só com a tabela vazia (senhas de env, hash BCrypt em runtime), API `/api/usuarios` (ADMIN) e página Usuários; `ConsoleProperties` e `console.usuarios` removidos do yml.
- **Fase 7 (08/12): feita** — `MovimentadorEstoque` (núcleo compartilhado: resolve empresa/produto/depósito, lock, ledger, saldo, flag de negativo) + `PayloadJson`; handlers `PRODUTOS` (upsert por empresa+sku), `NOTA_FISCAL` (entrada multi-item, agrupando por produto e travando em ordem de produto_id) e `VENDAS` (V3 `pedido`/`item_pedido`, baixa de estoque e idempotência pelo número do pedido -> status 5 via `EventoDuplicadoException`); botões de body no Gerar eventos. Plano do modelo ERP vivo completo.
- **V4 + base zerada (08/12):** `cliente` -> `integracao` (API `/api/integracoes`, página Integrações, `webhook.exigir-integracao`); `pedido.cliente` continua sendo o cliente final em texto. O volume `webhooks_pgdata` foi removido: o banco recomeça vazio, o Flyway roda V1..V5 e só ficam os seeds (perfis, catálogo de eventos e usuários admin/operador criados pelo `UsuarioSeeder`). Empresa/ERP/integração/produtos são criados pelo Streamlit.
- **Fase 8 (08/12): feita** — `cliente_final` por empresa + `pedido.cliente_id`: o evento VENDAS faz upsert pelo `clienteDocumento` (CPF/CNPJ validado por dígito), cria PROVISORIO quando não existe e reaproveita quando já existe; `clienteId` do ERP resolve um cadastro sincronizado. `pedido.cliente` fica como snapshot. Documento inválido é `PayloadInvalidoException`; no modo estrito (`webhook.vendas.exigir-cliente-final`) cliente não identificado é `ClienteDesconhecidoException` — as duas vão direto para a DLT. Borda: `POST /api/webhooks` responde 422 para contrato VENDAS incompleto antes de publicar. Console: página Clientes finais (promover PROVISORIO -> ATIVO).

## Armadilhas já encontradas

- **`ctr images import` de imagem multi-arch**: o `docker save` grava o index com todas as plataformas, mas o host só tem os blobs da plataforma local; o `ctr` tenta importar o index inteiro e morre com `content digest ...: not found` (visto no `metrics-server`). O `plataforma.sh` agora usa `docker save --platform <os/arch da imagem>`. Sintoma enganoso: o import "parece" ter rodado e o pod fica em `ImagePullBackOff`.
- **`docker volume prune` sem `-a` só apaga volumes ANÔNIMOS** (Docker 23+): volumes nomeados (`webhooks_pgdata`, `jenkins_home`, `k3d-webhooks-images`) sobrevivem. É o que o `plataforma.sh stop` roda; `docker volume prune -a` apaga os nomeados (inclusive o banco).
- **`plataforma.sh stop` derruba os containers do compose antes do prune**: o próximo `start` baixa `postgres`/`kafka` de novo e reconstrói a imagem da app se ela não estiver mais no nó do k3d. Se o cluster k3d estiver parado, o script pula `container prune`/`volume prune` para não destruir o cluster (ele não sabe recriá-lo).

- **`k3d image import` pode falhar em parte e ainda sair com sucesso**: o log mostra `failed to ingest ... short read: unexpected EOF` e depois `Successfully imported image(s)`. O pod fica em `ImagePullBackOff` (`pull access denied, repository does not exist`) e o `rollout status` estoura o timeout - ainda pior se o pod antigo também estava com a imagem perdida (pós-reboot), porque ele fica "pending termination". Conserto: rodar `k3d image import <imagem>:<tag> -c webhooks` de novo (foi o que resolveu) e conferir `kubectl get pods`. Desconfie de disco cheio (`df -h`).

- **Erro de statement aborta a transação no Postgres**: não dá para capturar uma violação de unique e continuar usando a mesma transação. Na corrida de pedido duplicado, a unique derruba a transação, o Kafka reentrega e o retry cai na checagem prévia (que aí sim registra status 5).
- **Teste com mock não pega erro de SQL**: `buscarPorNome` mapeava `senha_hash` de uma consulta que não selecionava a coluna - compilava e os testes unitários passavam, mas o login dava 401 sempre. Só apareceu no teste de integração (`UsuarioRepositorioTest`) contra o Postgres. Regra: SQL novo pede teste com banco de verdade.

- **Criar a linha antes do lock**: `SELECT ... FOR UPDATE` só trava linha existente. O primeiro movimento precisa do `INSERT INTO estoque ... ON CONFLICT DO NOTHING` antes do `SELECT`; travar primeiro não acharia nada para travar.
- **AJUSTE para o mesmo saldo não gera movimentação**: o `CHECK` exige `quantidade > 0` e `abs(saldo_novo - saldo_anterior)` seria 0. O handler trata como no-op (webhook responde com delta 0, sem linha no ledger).
- `ProducerRecord` não tem construtor `(tópico, chave, valor, headers)`: os construtores com `Iterable<Header>` exigem a partição (`null` = partitioner padrão). Sintoma: erro de compilação "String cannot be converted to Integer".
- **Spring Boot 4 modularizou o Flyway**: só `flyway-core` no classpath não liga a auto-configuração (nada de migração roda e o teste passa sem migrar). Precisa do `spring-boot-starter-flyway` (módulo `spring-boot-flyway`). Sintoma: `flyway_schema_history` simplesmente não existe depois de subir a app.

- **Console não pode assinar webhook de integração cadastrada.** O segredo da integração é mascarado na API de propósito, então o console não tem como reproduzi-lo: assinar com `WEBHOOK_SEGREDO` (global) dá 401 quando o par empresa/ERP tem segredo próprio. A correção é enviar pela API (`POST /api/webhooks`), que resolve o segredo no servidor.

- `docker compose exec` com heredoc/pipe exige **`-T`** ("the input device is not a TTY").
- Erro `additional properties 'postgres' not allowed` = recuo errado no `docker-compose.yml` (serviço precisa estar dentro de `services:`, com 2 espaços; só espaços, sem TAB). Validar com `docker compose config --quiet`.
- Para simular crash de verdade use `pkill -9 -f "[W]ebhookReceiverApplication"` (o padrão com colchetes evita que o `pkill` case com a própria linha de comando do shell e o mate junto); Ctrl+C faz shutdown gracioso e pode confirmar o offset.
- Após `kill -9`, o novo consumidor pode demorar até ~45 s (`session.timeout.ms`) para receber as partições.
- `CURRENT-OFFSET` no `kafka-consumer-groups --describe` é o **próximo** offset a ler (o commitado).
- Postgres no host usa a porta **5433** (5432 pode estar ocupada por instalação local).
- **Spring Kafka 4.x** usa sufixo **`-dlt`** no tópico de dead letter (era `.DLT` até a 3.x). O `NewTopic` do `KafkaConfig` precisa usar o mesmo nome, senão o recoverer fica preso em `UNKNOWN_TOPIC_OR_PARTITION`, a recuperação falha e o offset **não** é confirmado (o evento reprocessa em loop).
- Não chame `REQUIRES_NEW` de dentro do `catch` de um método `@Transactional` para gravar o erro: a transação externa (que ainda não sofreu rollback) segura o lock da unique `(kafka_particao, kafka_offset)` e o INSERT da transação nova trava. O registro tem que acontecer **fora** da transação (no error handler/recoverer).
- `DefaultErrorHandler.commitRecovered` é `false` por padrão. Com recoverer, é preciso `setCommitRecovered(true)` para confirmar o offset depois da DLT; sem isso a mensagem volta para a recuperação.
- `@ConfigurationPropertiesScan` precisa do import `org.springframework.boot.context.properties.ConfigurationPropertiesScan` (mesmo pacote de `@ConfigurationProperties`, não o de `autoconfigure`).
- `@Valid` no record **aninhado** de `@ConfigurationProperties` é obrigatório: sem ele os `@Min`/`@NotBlank` de dentro são silenciosamente ignorados.
- `/actuator/health` **não** olha o Kafka (não existe `KafkaHealthIndicator` no Boot 4.2). Health `UP` com broker parado é o esperado; confirmei parando o container.
- `ExemploTransacaoTest` usa o Postgres de `localhost:5433`: `./mvnw test` sem `docker compose up -d` falha nesse arquivo. `./mvnw -Dtest='!ExemploTransacaoTest' test` roda o resto. Melhoria futura: Testcontainers.
- Teste que grava no banco precisa limpar em `@BeforeEach` **e** `@AfterEach` — como `@SpringBootTest` não é transacional, o teste que comita deixa linha para trás.
- `kafka_consumer_fetch_manager_records_lag_max` é **gauge por partição** e fica `NaN` enquanto a partição não tiver fetch: `NaN` não é zero, é "nunca medido" (buraco no gráfico). `records_consumed_rate` é EWMA (decai), não é "taxa agora" — para taxa, derive do counter.
- `json.dumps` do Python gera `{"falhar": true}` (com espaço) e o `ProcessadorWebhook` procura a substring exata `"falhar":true`: o evento de falha virou sucesso. No simulador, use `separators=(",", ":")`. Defeito de desenho real: decisão de negócio por substring de string crua é frágil.
- `while True` em script Streamlit **trava os widgets** (o rerun só acontece quando o script termina). Use `@st.fragment(run_every=...)`. Para testar painel sem navegador: `streamlit.testing.v1.AppTest`.
- `st.form("x")` ocupa a chave `x` no `st.session_state`: guardar estado próprio na mesma chave estoura `StreamlitWidgetAlreadyInstantiatedError`. Use chaves diferentes (ex.: form `simulador`, estado `simulacao`).
- **Spring Boot 4 usa Jackson 3** (`tools.jackson.databind.ObjectMapper`) em runtime; `com.fasterxml.jackson` só aparece em escopo de teste. Importar o pacote antigo compila nos testes e quebra em runtime.
- `NamedParameterJdbcTemplate` não tem `queryForList(String, Class)` (é método de `JdbcTemplate`): use `query(sql, Map.of(), (rs, n) -> rs.getString(1))` ou `getJdbcTemplate()`.
- Spring Security 7 inclui a autoridade interna `FACTOR_PASSWORD` no `Authentication`: ao listar perfis para a UI, filtre só `ROLE_*`.
- `db/init/*.sql` não existe mais: o schema é do Flyway. Em banco antigo sem `flyway_schema_history`, o baseline marca a V1 como aplicada e só a V2 roda; em banco vazio, V1 e V2 rodam em ordem. Nunca edite migração já aplicada (checksum).
- HTTP Basic sem TLS e segredo de integração em texto puro no banco são aceitáveis só no estudo local: em produção, HTTPS + cofre/KMS (o HMAC precisa do segredo recuperável, não de hash).
- O Postgres do compose tem `max_connections=30` e cada app Spring segura 10 (Hikari): com duas apps no ar, `./mvnw test` estoura "too many clients already". Pare uma instância antes de rodar a suíte.
- **Depois de reboot do PC**, o nó do k3d pode voltar `NotReady` porque os certificados foram gerados com o relógio adiantado (RTC em TZ local + NTP corrigindo depois do boot). Sintoma: `x509: certificate ... not yet valid` no `docker logs k3d-webhooks-server-0`. **Causa raiz:** `timedatectl` mostra `RTC in local TZ: yes` — o RTC guarda UTC e o sistema lê como -03, então no boot o relógio fica ~3h adiantado até o NTP. Correção permanente: `sudo timedatectl set-local-rtc 0`. O `./scripts/plataforma.sh start` repara sozinho: espera o NTP **antes** de subir o nó, varre todos os `.crt` de `agent/` e `server/` e apaga os que têm `notBefore` no futuro. A varredura precisa ser ampla: em 08/12 o `serving-kube-apiserver.crt` no futuro derrubava o próprio API server (`controller-manager exited: ... not yet valid`) e o nó nunca ficava Ready mesmo com os certificados do kubelet regenerados; com CA no futuro o script pede recriar o cluster. A conferência de "pronto" usa o `Lease` de `kube-node-lease` (renovado a cada ~10 s), não o `lastHeartbeatTime` da condição Ready (reescrito só a cada ~5 min: nó saudável parecia velho e o script reprovava).
- `set -o pipefail` + `grep -q` num pipeline cujo produtor é grande: o `grep` sai no primeiro match, o produtor leva SIGPIPE e o pipeline retorna falha mesmo tendo encontrado. Use `grep -c` e compare (ou capture em variável).
- **Imagens do nó do k3d somem depois de reboot**: com o disco acima de 85% o kubelet roda coleta de imagens (`Insufficient free disk space ... Failed to free ... by deleting unused images`, uma vez `freed 302678574 bytes`) e apaga o que ninguém está usando — inclusive `pause`, coredns e metrics-server. Sem `pause`, nenhum pod cria sandbox (`failed to get sandbox image ... dial tcp: lookup registry-1.docker.io: Try again`; o DNS dentro do nó também não resolve externo). O `./scripts/plataforma.sh start` reimporta do host, via `docker save | ctr -n k8s.io images import -`, a `pause`, as imagens dos deployments do kube-system e a da app, conferindo por `ctr images ls`. Não dá para confiar no `k3d image import`: ele pode falhar e ainda imprimir `Successfully imported` (visto: `ctr: content digest ... not found`). A causa raiz continua sendo disco cheio: liberar espaço (ou subir `image-gc-high-threshold`) é o que evita repetir.
- `@Valid` em `List` é deprecated no Hibernate Validator (HV000271): use `List<@Valid T>`.
- `python3 -m venv` falha no Mint/Ubuntu 24 sem `sudo apt install python3.12-venv` (falta `ensurepip`).
- `pkill` na app mata controller **e** consumidor: o painel passa a dar `Connection refused` (correto — a app morreu). Para simular só o consumidor fora, subir com `--spring.kafka.listener.auto-startup=false`: o `POST /webhooks` continua 202, o grupo fica sem membros e o LAG cresce. Nesse estado as métricas do cliente Kafka **não existem** (não é zero, é série ausente).
- Janela fixa de painel esconde teste pequeno depois de um pico grande (600 req/s achata 6 eventos). Solução: janela em segundos (30 s a 15 min) + **marco de cenário** — `scripts/cenarios.sh` escreve `app-cenario.marco` e o painel zera o histórico ao ver o mtime mudar. Mesma ideia de *deploy marker*/anotação no Datadog.
- **Gauge com nome terminando em `.total` desaparece (ou colide)**: `_total` é sufixo reservado a counter no OpenMetrics. `webhook.lag.broker.total` foi exportado como `webhook_lag_broker`, colidiu com o gauge por partição e as séries `{partition="0|1|2"}` **não apareciam** no `/actuator/prometheus` (só uma linha, sem tag, com 0). Renomeado para `webhook.lag.broker.mensagens`. Sintoma enganoso: parece que o `@Scheduled` não roda; o certo é olhar a exposição do endpoint, não o código.
- `./mvnw spring-boot:run` com LAG > 0 **reprocessa o backlog** ao subir (at-least-once). Em 03/12 o app ficou 13 min consumindo 966 eventos de testes antigos a ~1,2 msg/s, porque 36% eram `"falhar":true` e cada falha custa ~2,3 s de partição (2 backoffs de 1 s + DLT + status 4). Não estava travado. Antes de rodar cenário novo: conferir LAG e, se for dado sintético, `--reset-offsets --to-latest`.
- `pgrep -f 'dev.bruno.webhookreceiver.WebhookReceiverApplication'` **casa com o próprio comando** (a string está na linha de comando do shell) e o `kill` mata o shell: use sempre o truque dos colchetes (`[W]ebhookReceiverApplication`).
- `conferir "..." "$x" -le 1 && [ "$x" -ge -1 ]` no `cenarios.sh` **não** valida a segunda condição: o `&&` fecha o comando e o resultado do segundo `[` não entra em `FALHAS`. Use um argumento só (valor absoluto: `"${x#-}" -le 1`).
- `awk '/webhooks/'` em `kafka-consumer-groups --describe` casa também com `webhooks-dlt`: ancorar em `$2 == "webhooks"`, senão o LAG soma lixo.
- Pod preso em `CreateContainerError` com `failed to reserve container name ... another CreateContainer request is in progress`: estado preso do containerd do nó depois de muitos restarts. `kubectl delete pod -l app=webhook-receiver` resolveu; se voltar, reinicie o nó (`docker restart k3d-webhooks-server-0`).
- Neste k3d, `host.k3d.internal` **não** existia no CoreDNS (`NodeHosts` só tinha o nó). Sintoma: o pod morre no boot com `No resolvable bootstrap urls given in bootstrap.servers` (exit 1). Correção no `docs/COMANDOS.md` (patch do configmap `coredns`); conferir com `nslookup` de um pod busybox -> `172.19.0.1`.
- Pod `Running` mas não `Ready` com log repetindo `Rebootstrapping ... Cluster(id = null, nodes = [host.k3d.internal:29092])`: Kafka/Postgres do host fora do ar. `docker compose up -d` antes de investigar a app.
- Mesma tag de imagem + `imagePullPolicy: IfNotPresent`: depois de rebuildar, o pod continua rodando a imagem velha. `k3d image import ...` e depois `kubectl delete pod` (ou versione a tag).
- HPA mostra `TARGETS cpu: <unknown>` no k3d até o metrics-server funcionar; no k3d ele precisa do argumento `--kubelet-insecure-tls` (certificado do kubelet é self-signed). Conferir com `kubectl top nodes`.
- `kubectl logs` sem `--previous` mostra só a tentativa atual; para saber por que o container anterior morreu use `kubectl logs -l app=webhook-receiver --previous`.
- `jenkins-plugin-cli` grava em `/usr/share/jenkins/ref/plugins` por padrão (dentro do container efêmero). Para persistir no volume: `--plugin-download-directory /var/jenkins_home/plugins`.
- Jenkins com JCasC mas sem `-Djenkins.install.runSetupWizard=false` no **primeiro** boot fica preso no assistente (HTTP 403) e grava admin/segurança no volume; o JCasC não sobrescreve. Se acontecer: apagar o volume e começar de novo.
- Pipeline com `file://` Git: precisa de `-Dhudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT=true`; repo montado de outro usuário ainda dá `dubious ownership` → `git config --global --add safe.directory /workspace` (e `/workspace/.git`).
- POST de build no Jenkins (curl) exige crumb **e** o cookie da mesma sessão: pegue o crumb com `-c cookies.txt` e envie com `-b cookies.txt`, senão 403.
- `when { branch 'main' }` dentro de Pipeline job simples pode pular o stage sem aviso (sem `GIT_BRANCH`); no Multibranch funciona. Preferir parâmetro explícito quando não há Multibranch.
