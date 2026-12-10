# ESTUDOS — playbook consolidado (conceito -> prática -> resposta curta)

Caderno final do projeto: cada conceito abaixo foi **praticado aqui** (receptor de webhooks
Spring Boot + Kafka + Postgres, console Streamlit, k3d, Jenkins). Serve para revisar e para
explicar em voz alta. O "como operar" fica em `COMANDOS.md`/`PLAYBOOK.md`; aqui fica o "por quê".

## Temas de estudo

**Ferramentas:** Kafka, Spring Boot 4, PostgreSQL/SQL, Flyway, Kubernetes (k3d), Docker,
CI/CD (Jenkins, Bitbucket Pipelines, Spinnaker), GCP (Pub/Sub, Dataflow, Spanner),
Datadog/observabilidade, JUnit/Mockito, REST/JSON, Streamlit.

**Base prática:** 15+ anos de dev, Java backend, sistema de webhooks em produção (sistema legado),
integrações ERP, Python/Streamlit/PostgreSQL, SQL.

---

# Parte 1 — Do negócio ao Kafka

## História principal: sistema de webhooks legado

- Servlet REST recebe o POST, valida assinatura HMAC-SHA256 do body (um timestamp no body torna
  cada assinatura única) e grava na tabela `webhook` (PostgreSQL) com empresa/ERP, tipo de evento
  (PRODUTOS/ESTOQUE/VENDAS/NOTA FISCAL) e ERP (erp-exemplo...).
- Status: 1 pendente, 2 iniciado, 3 sucesso, 4 erro, 5 cancelado (duplicado). Nada é apagado;
  request e response ficam na tabela. Retentativa com coluna de agendamento.
- Um `.jar` (daemon) em outra VM, acionado por cron/.service a cada minuto: `--verificar-fila`
  busca pendentes e dispara `--processar-webhook` via FIFO com chave composta
  `fifo_empresa_erp_evento` (ordem por chave). Concorrência por `flock`; um "lixeiro" devolve à
  fila eventos presos em status 2. Monitoramento com Streamlit.

**Pontos de atenção que o estudo investigou:**
- `flock` só vale em uma máquina -> evolução: `SELECT ... FOR UPDATE SKIP LOCKED` ou Kafka
  (é o que este projeto demonstra).
- Limite de tentativas / poison message -> resolvido com DLT + status 4.
- Ordem ao devolver um evento antigo à fila -> Kafka garante ordem por chave na partição.

## Sistema legado x Kafka

| Sistema legado | Este projeto (Kafka) |
|---|---|
| Tabela `webhook` como fila | Kafka como fila (buffer, ordem, entrega) |
| FIFO por chave `fifo_empresa_erp_evento` | Chave da mensagem -> mesma partição -> ordem por chave |
| `flock` (só uma máquina) | Consumer group: partições divididas entre instâncias |
| "Lixeiro" para eventos presos em status 2 | Rebalance + reentrega automática (offset não confirmado) |
| Status 5 (duplicado) | Consumidor idempotente (+ unique por partição/offset) |
| Retentativa com coluna de agendamento | Retry com backoff / tópico de retry |
| Eventos com erro parados | DLQ (`webhooks-dlt`) + status 4 |
| Tabela = fila + estado | Tabela = só registro, status e idempotência |

**Frase:** *"Kafka cuida do transporte; a tabela cuida do estado por mensagem."*

---

# Parte 2 — Kafka na prática

**Por que existe a tabela, se o Kafka já garante tanta coisa:** "O Kafka garante entrega, ordem
por partição e reentrega, mas offset e efeito colateral não são atômicos. A idempotência do efeito
é responsabilidade do consumidor. Uso uma tabela com constraint única por (partição, offset), na
mesma transação do processamento: isso me dá idempotência real, status por mensagem, auditoria e
reprocessamento seletivo — o que o Kafka sozinho não dá (ele só sabe até que offset o grupo leu)."

**At-least-once (experimento feito):** "Derrubei o consumidor com `kill -9` no meio do
processamento. O grupo ficou com LAG 1 porque o offset só é confirmado depois que o listener
termina. Ao subir de novo, a mesma mensagem voltou com o mesmo offset. É at-least-once: não perde
mensagem, mas pode duplicar. Por isso o consumidor precisa ser idempotente."

**Chave, partição e ordem:** a chave `empresa_erp_evento` decide a partição (hash), e ordem só
existe **dentro** da partição. Mesma chave = mesma partição = ordem por chave; chaves diferentes
processam em paralelo. É o equivalente do FIFO do sistema legado. Cuidado: dois eventos do mesmo
produto podem ter chaves diferentes (empresas diferentes) -> a ordem do Kafka **não** protege o
saldo; o lock no banco protege.

**Consumer group:** consumidores do mesmo grupo dividem as partições (escala horizontal até o
número de partições); grupos diferentes leem o mesmo fluxo (ex.: um grupo de auditoria). Não é
"um consumidor por chave". Com 5 pods e 3 partições, 3 consomem e 2 ficam ociosos.

**Headers do Kafka (implementado):** a chave é ambígua quando um valor tem "_" (`empresa_A_ERP_EVENTO`).
O producer manda `empresa`/`erp`/`evento` também como headers (`ProducerRecord`); o consumidor lê
`record.headers()` e cai no `split("_", 3)` só quando não há headers (backlog antigo). A chave
continua igual porque é ela que decide a partição. O recoverer da DLT preserva os headers
originais; ao reprocessar da DLT, republique com eles (menos os `kafka_dlt-*`).

**Retry bloqueante x tópico de retry:** bloqueante (backoff no consumidor) preserva a ordem por
chave mas segura a partição; tópico de retry libera a partição mas perde a ordem. No sistema legado a
ordem por chave era requisito.

**Mensagem envenenada (retry + DLQ + status 4, implementado):** "Uma mensagem que sempre falha
não pode travar a partição para sempre nem ser descartada em silêncio. Configurei
`DefaultErrorHandler` com `FixedBackOff` de 1 s e 2 retries — retry bloqueante, que preserva a
ordem por chave mas paga head-of-line blocking. Esgotadas as tentativas, o
`DeadLetterPublishingRecoverer` publica em `webhooks-dlt` com a mesma chave e headers de origem
(tópico, partição, offset, exceção). O offset só é confirmado **depois** que a DLT aceita a
mensagem (`commitRecovered`), então não há perda: no pior caso duplica na DLT. No banco, gravo
status 4 com `tentativas` e a exceção em `response`, em uma transação `REQUIRES_NEW`."

**Por que a DLQ não é a solução final:** a mensagem na DLT ainda precisa de um caminho de
reprocessamento (aqui: `POST /api/dlt/{particao}-{offset}/reprocessar`). A DLT é um
"estacionamento com evidência", não um lixo.

**Não-retentável (implementado):** payload inválido não melhora com retry. `addNotRetryableExceptions`
manda direto para a DLT (1 execução, `tentativas = 1`) em vez de gastar os ~2 s de backoff. A
mensagem fica auditável e volta pelo reprocessamento depois da correção (ex.: cadastrar o produto).

**Custo medido de mensagem envenenada:** com `FixedBackOff(1000, 2)`, cada falha custa ~2,3 s de
partição parada (2 backoffs + DLT + status 4 em `REQUIRES_NEW`). Backlog de 966 eventos com 36% de
falha levou 13 min (~1,2 msg/s) — a conta `348 × 2,3 s ≈ 13 min` fecha. É o argumento honesto
contra retry bloqueante e a razão de existir a DLT.

**LAG:** `log-end-offset − offset commitado`. `CURRENT-OFFSET` no `kafka-consumer-groups --describe`
é o **próximo** offset a ler. `records-lag-max` do cliente congela quando o consumidor está no
backoff/rebalance; a verdade está no broker (`AdminClient`).

---

# Parte 3 — Idempotência e eventos de domínio

**Dois tipos de duplicata:** (1) reentrega técnica do Kafka -> mesma partição + mesmo offset ->
`UNIQUE` + `ON CONFLICT DO NOTHING`; (2) duplicado de negócio (ERP reenvia o mesmo evento) ->
offsets diferentes -> `hash_body` + status 3 -> grava como status 5. Só conta como duplicado se o
anterior teve sucesso.

**Outras formas de idempotência:** operação naturalmente idempotente (upsert), chave de dedup em
Redis com TTL, tabela "inbox" relacional (a escolhida).

**Duplicado de negócio no domínio (implementado):** a dedup por hash só pega body idêntico. Para
VENDAS, o número do pedido é a chave de negócio: o handler checa antes de escrever e lança
`EventoDuplicadoException`; o processador grava status 5 e não retenta. A unique
`(empresa_id, numero)` é a defesa final na corrida (aí o retry do Kafka reencontra a checagem).

**Handler de evento (implementado):** `ProcessadorEvento` (interface) + `DespachanteEventos`
(mapa código -> bean). Evento sem handler não é erro: response "sem regra de dominio", status 3.
Extensível para novos eventos sem tocar no processador.

**Dual write e outbox:** gravar no banco E publicar no Kafka em operações separadas pode divergir.
O padrão é o **outbox**: gravar o evento numa tabela na mesma transação e um processo publicar no
Kafka. No desenho atual o controller só escreve no Kafka e o consumidor só escreve no banco,
então não há dual write.

**Estoque: saldo materializado x ledger:** `estoque.quantidade` é o saldo atual (leitura rápida,
atualizado sob lock); `movimentacao_estoque` é o histórico imutável (cada linha explica a mudança
com saldo anterior -> novo). O ledger é a fonte auditável; o saldo é um cache consistente mantido
na mesma transação. Reconciliação: última movimentação x saldo (SQL em `COMANDOS.md`).

**Lock pessimista x ordem por chave:** a ordem do Kafka garante sequência por chave, mas dois
eventos do mesmo produto podem vir de chaves diferentes. `SELECT ... FOR UPDATE` na linha de
`estoque` serializa; o ledger e o saldo mudam na mesma transação. Multi-item: travar sempre na
mesma ordem (`produto_id`) para evitar deadlock.

**Regra dependente de outra tabela:** não existe `CHECK (quantidade >= 0)` em `estoque` porque a
regra depende de `empresa.permitir_estoque_negativo`; validação no handler, dentro da transação.

**Identidade do cliente final (implementado):** `pedido.cliente` é um **snapshot** do texto que o
ERP mandou; `pedido.cliente_id` aponta para `cliente_final`, cadastro por empresa com
`documento` (CPF/CNPJ normalizado e validado por dígito verificador) único. O upsert do evento é
`INSERT ... ON CONFLICT (empresa_id, documento) DO UPDATE`: documento desconhecido nasce
`PROVISORIO` (nunca perde a venda) e o console promove para `ATIVO`; um cadastro já promovido não
é sobrescrito pelo ERP. Três defesas em camadas: (1) borda valida o contrato e devolve 422;
(2) documento inválido é `PayloadInvalidoException` (DLT, não retenta); (3) modo estrito
(`webhook.vendas.exigir-cliente-final`) trata cliente não identificado como
`ClienteDesconhecidoException` (DLT), para quando o contrato exige cliente cadastrado. O id externo
do ERP resolve o cadastro sem documento, mas só se já foi sincronizado.

**Snapshot x FK:** guardar só a FK perde o nome histórico (o cadastro pode ser renomeado ou
inativado); guardar só o texto perde agrupamento e deduplicação. Guardar os dois é o padrão de
sistemas de pedido: a FK é a identidade atual, o texto é o que o documento original dizia.

---

# Parte 4 — PostgreSQL e transações

**SQL avançado já usado:** índice parcial `WHERE status IN (1, 4)`; índice *covering* com
`INCLUDE`; `INSERT ... ON CONFLICT ... RETURNING`; `ON CONFLICT DO UPDATE` (acumulando
`tentativas`); `EXISTS`; `CHECK`; `FOR UPDATE`; `FOR UPDATE SKIP LOCKED`; CTE + `FILTER`;
window function x `DISTINCT ON`; `EXPLAIN (ANALYZE, BUFFERS)` com Seq/Index/Index Only Scan;
`VACUUM`/visibility map.

**Transação pelo proxy do Spring (provado por teste):** a auto-invocação não passa pelo proxy
(`REQUIRES_NEW` é ignorado); a chamada de outro bean suspende a transação de fora; exceção
*checked* comita sem `rollbackFor`. É a explicação de por que o status 4 é gravado em bean
separado.

**Por que `REQUIRES_NEW` no status 4:** a transação do processador deu rollback e a linha não
existe mais; além disso, gravar de dentro do `catch` manteria o lock da unique
`(partição, offset)` e o INSERT da transação nova travaria em deadlock.

**Erro de statement aborta a transação:** no Postgres, depois de uma violação (unique, FK) a
transação inteira fica abortada até rollback. Não dá para capturar `DuplicateKeyException` e
continuar usando a mesma transação: é por isso que a corrida de pedido duplicado é resolvida pelo
retry do Kafka, não por um `catch` local.

**Constraints como documentação executável:** unique `(kafka_particao, kafka_offset)` (reentrega),
`(empresa_id, numero)` (pedido), `(webhook_id, produto_id, deposito_id)` (movimento duplicado),
índice parcial de `codbarras` (só quando não nulo), `CHECK` de saldo do ledger.

**Gestão de conexões:** Hikari segura 10 por app; o compose tem `max_connections=30`. Duas apps no
ar + suíte de testes estoura "too many clients already".

---

# Parte 5 — Schema versionado: Flyway

**Como funciona:** cada alteração vira um arquivo imutável `V<n>__descricao.sql`; o Flyway guarda
em `flyway_schema_history` o que aplicou (versão + checksum) e executa só o que falta, em ordem,
em transação. Regra de ouro: **nunca editar migração aplicada** (checksum muda e ele recusa);
correção é migração nova.

**Banco que já existia:** `baseline-on-migrate=true` + `baseline-version=1` marcam a V1 como
aplicada sem reexecutar o passado; a V2 em diante roda normal. Banco vazio: V1, V2... na ordem.

**Neste projeto:** `V1` documenta o schema antigo (`webhook` + `cliente`); `V2` cria o modelo ERP
(empresa/erp/evento/usuario/deposito/produto/estoque/movimentacao) com backfill e seeds; `V3`
adiciona `pedido`/`item_pedido`; `V4` renomeia `cliente` para `integracao` (a credencial do par
empresa/ERP, não o cliente final do pedido). `db/init` saiu do repo e do compose.

**Janela de indisponibilidade x expand/contract:** uma migração que remove coluna usada pelo pod
antigo exige parar a versão antiga antes. Alternativa avançada: expand/contract em duas
migrações (V2 adiciona, V3 remove depois do deploy). Neste projeto o pod antigo estava parado.

**Spring Boot 4 modularizou o Flyway:** só `flyway-core` no classpath não liga a
auto-configuração (nada migra e o teste passa sem migrar!). Precisa de
`spring-boot-starter-flyway` (+ `flyway-database-postgresql`). Lição: teste verde não prova que a
migração rodou; confira `flyway_schema_history`.

---

# Parte 6 — Segurança

**Segredo HMAC x senha (contraste central):**
- **Senha** -> hash de mão única (BCrypt: salt embutido + custo ajustável). Vazamento do banco não
  expõe a senha; a mesma senha gera hashes diferentes; `matches` recalcula com o mesmo salt.
- **Segredo HMAC** -> reversível (a aplicação precisa do valor original para calcular a
  assinatura). Vai para cofre/KMS, **nunca** para hash.

**Assinatura HMAC:** `HMAC-SHA256(segredo, conteúdo)` em hex; o receptor recalcula e compara com
`MessageDigest.isEqual` (tempo constante, não vaza prefixo). Ela prova que a integração conhece o
segredo compartilhado, sem trafegar o segredo.

**O que entra no HMAC (v2):** não basta assinar o body. Os headers `X-Empresa`/`X-Erp`/`X-Evento`
decidem roteamento, qual segredo usar e a deduplicação: assinar só o body deixa trocar o evento (e a
empresa, quando o par cai no segredo global) mantendo a assinatura válida. A v2 assina
`empresa \n erp \n evento \n timestamp \n body` (separadores porque header HTTP não carrega CR/LF e
o body vai por último) e o `X-Timestamp` dentro de uma janela (`webhook.assinatura.janela-segundos`)
fecha replay. A v1 (só body) segue aceita com `aceitar-v1` durante a migração: mudança de contrato se
versiona, não se quebra de uma vez.

**Segredo por integração:** a integração cadastrada tem segredo próprio (precedência); sem cadastro,
vale o global enquanto `webhook.exigir-integracao=false`; modo estrito = 401.

**Console não pode assinar:** o segredo da integração é mascarado na API de propósito. O console
chama `POST /api/webhooks` (autenticado) e a **API** assina no servidor. O mesmo vale para o
simulador de carga, que usa o `ServicoRecebimento` em vez de HTTP para si mesmo.

**Padrão de API key:** segredo mostrado **uma vez** na criação/rotação; listagens só mascaradas
(`se****to`). Se perdeu, rotaciona.

**Usuários:** tabela `usuario` com hash BCrypt; `UserDetailsService` lê do banco; desativado vira
`disabled` (o Spring recusa o login). Seed só com a tabela vazia, senha de env, hash em runtime.

**HTTP Basic sem TLS** só serve para estudo local: em produção HTTPS + cofre/KMS.

**Validação de entrada:** records com Bean Validation na borda da API (`@NotBlank`, `@Size`...);
payload de evento validado no handler (vira erro de negócio, não 500).

---

# Parte 7 — Spring Boot a fundo

**`@ConfigurationProperties` (record validado) x `@Value`:** binding tipado e imutável, relaxed
binding (`WEBHOOK_RETRY_MAX_TENTATIVAS` -> `retry.max-tentativas`) e config inválida derruba o
**boot**, não o processamento. `@Value` só para valor solto/SpEL. `@Valid` no record aninhado é
obrigatório (sem ele os `@Min` de dentro são ignorados).

**Actuator/health:** `/actuator/health` fica UP mesmo com o broker parado — o Spring Boot **não
tem** `KafkaHealthIndicator` (conferido nos jars). Consumidor se monitora por LAG, DLT, status 4 e
taxa de erro. `show-details` só no perfil local (expõe topologia).

**Jackson 3:** no Spring Boot 4 o runtime usa `tools.jackson.databind.ObjectMapper`
(`com.fasterxml.jackson` só em teste). Importar o pacote antigo compila nos testes e quebra em
runtime. Payload dos handlers é lido pelo modelo de árvore (`JsonNode.path/asString/decimalValue`).

**Testes:** JUnit 5 + Mockito para regra com banco mockado; `@SpringBootTest` com Postgres real
para SQL/transação/lock (mock não pega erro de SQL!); `streamlit.testing.v1.AppTest` para o
console. Limite do mock é documentado em cada teste.

**Erros legíveis (implementado):** na borda, `@RestControllerAdvice` com handlers específicos + catch-all garante sempre o mesmo `ErroApi`; `ErrorResponse` preserva 404/405/415, `DataIntegrityViolationException` vira 409 sem SQL e `server.error.include-message/stacktrace = never` fecha a porta do JSON de erro padrão. No consumidor, o recoverer recebe o embrulho (`ListenerExecutionFailedException`), então a classificação desce a cadeia de causas e grava a categoria (`PAYLOAD_INVALIDO`, `REGRA_DE_NEGOCIO`, `CONFLITO_DE_DADOS`, `ERRO_INTERNO`...) em `response`, com a exceção completa no log. *"O console mostra o que aconteceu; o log mostra por quê."*

**Limitação conhecida:** `@SpringBootTest` não é transacional; teste que comita precisa limpar em
`@BeforeEach` e `@AfterEach`.

---

# Parte 8 — Observabilidade / Datadog

**Encanamento:** app -> `/actuator/prometheus` (OpenMetrics, via `micrometer-registry-prometheus`)
-> coletor -> painel. No Datadog: `micrometer-registry-datadog` -> Agent (DogStatsD) -> Datadog. O
Agent é quem fala com a internet; a aplicação nunca precisa de saída externa.

**Quatro pilares:** métricas (números no tempo), logs (texto estruturado, caro em volume),
APM/traces (`-javaagent` instrumenta HTTP/JDBC/Kafka sem código), monitores (regra sobre
métrica/log). `trace_id` no MDC liga log a trace.

**O que monitorar aqui, em ordem:** LAG por partição; taxa de status 4 por empresa; tamanho e
crescimento da DLT (incidente silencioso); p99 do processamento (estoura `max.poll.interval.ms`
-> rebalance); taxa de rebalance; taxa de status 5. *"Health UP não é negócio saudável."*

**Infra x negócio:** Micrometer já publica do cliente Kafka (`records.lag`, rebalance, latência
HTTP). O que **só a aplicação sabe** é `webhook.eventos{resultado="sucesso|duplicado|falha|reentrega"}`
— incrementado **depois do commit** (dentro da transação contaria rollback).

**Counter x gauge x tag:** counter cumulativo (painel deriva Δ/Δt); gauge instantâneo (LAG,
memória); cada tag vira série cobrada — `resultado`/`status` sim, `empresa` não.

**LAG no broker:** `records-lag-max` é atualizado no fetch e **congela** no backoff/rebalance; a
verdade é `log-end-offset − offset commitado` via `AdminClient` (`webhook.lag.broker{partition}`).
*"Se o lag do broker sobe e o do cliente está reto, o consumidor está travado, não a fila vazia."*

**Consistência counter x gauge:** counter diz o que a app **contou**; `webhook.status{status}` diz
o que o **banco tem** (`GROUP BY status` a cada 5 s). Na mesma unidade (Δ/Δt) devem andar colados;
divergência é bug de instrumentação/commit. Amostragem diferente (2 s x 5 s) faz as taxas
instantâneas divergirem: compare média móvel.

**Convenção de nome:** `_total` é reservado a counter no OpenMetrics. Gauge
`webhook.lag.broker.total` foi exportado como `webhook_lag_broker` e colidiu com o gauge por
partição (séries sumiram do endpoint). Nomear `webhook.lag.broker.mensagens` resolveu. *"A
métrica não aparecia porque o nome colidia; olhei a exposição do endpoint, não o código."*

**Janela de painel:** janela fixa esconde teste pequeno depois de pico grande; usar janela em
segundos + **marco de cenário** (`app-cenario.marco`), a mesma ideia de *deploy marker*/anotação.

---

# Parte 9 — GCP (mapeado para este projeto)

**Pub/Sub x Kafka, em uma frase:** "Mesmo problema, modelos diferentes: o Kafka me dá controle
posicional (offset por partição) e ordem por partição ao custo de operar o cluster; o Pub/Sub me
dá ack individual por mensagem e escala automática ao custo de perder controle posicional. Os dois
exigem consumidor idempotente."

| | Kafka (aqui) | Pub/Sub |
|---|---|---|
| Progresso | offset por partição, commit do consumidor | ack por mensagem, sem offset |
| Reentrega | offset não comitado | `ackDeadline` estourado (padrão 10 s) |
| Ordem | por partição (chave `empresa_erp_evento`) | por *ordering key* na subscription |
| DLQ | `DeadLetterPublishingRecoverer` + `commitRecovered` | dead letter topic na subscription (`maxDeliveryAttempts`) |
| Métrica de atraso | LAG | `num_undelivered_messages`, `oldest_unacked_message_age` |

**Idempotência migrando para Pub/Sub:** `messageId` cobre **reentrega** (mesmo ID quando o
Pub/Sub reenvia), então `UNIQUE (message_id)` + `ON CONFLICT DO NOTHING` substitui
`UNIQUE (partição, offset)`. Mas **duplicata de publicação gera `messageId` diferente** (publisher
republicou após perder a confirmação) — a segunda camada (`hash_body` + status 3 -> 5) continua
necessária. Mesma separação "duplicata técnica x de negócio".

**Dataflow (Beam):** é processamento de fluxo, não fila. `Pipeline -> PCollection -> PTransform`;
o mesmo código roda batch (bounded) e streaming (unbounded) trocando o source; autoscaling de
workers. Evento atrasado: **windowing por event time** + `withAllowedLateness` e trigger (sem
lateness o dado atrasado é descartado na janela fechada). Beam deduplica por `messageId` ao ler
Pub/Sub (`PubsubIO`), mas sem garantia de janela ilimitada. Vale a pena com agregação por janela,
join de fluxos ou reprocessamento histórico.

**Spanner:** o diferencial é o **TrueTime** -> *external consistency* (serializável global) entre
regiões. `PRIMARY KEY` obrigatória, interleaving de tabela filha (não resolve hotspot), leituras
`strong`/`stale`/`read-only` (snapshot sem lock). **Risco:** chave monotônica (`BIGSERIAL`,
timestamp) concentra escritas na última faixa = hotspot — o mesmo fenômeno da partição quente no
Kafka (aqui a partição 1 ficou com 0 mensagens e a 0 com 62). **Mitigação:** prefixo de hash/shard
(`empresa_id` + hash, ou sequence `BIT_REVERSED_POSITIVE`), pagando com índice secundário para
busca por `id`. Domínio single-region e volume moderado: Postgres resolve.

---

# Parte 10 — Kubernetes e Docker (praticado no k3d)

**O que está no cluster:** Deployment (imagem do commit, `requests` de CPU sem `limits`, limite de
memória, `securityContext`), Service ClusterIP, ConfigMap, Secret, HPA 1–5, probes
startup/liveness/readiness, shutdown gracioso.

**Probes separadas:** `startup` dá até 60 s para a JVM subir sem o liveness matar; `liveness`
reinicia se travar e **não** olha dependência externa (senão Kafka fora derruba todos os pods);
`readiness` tira do Service sem matar. Nenhuma detecta Kafka/Postgres: consumidor se monitora por
LAG e status.

**Shutdown gracioso:** `server.shutdown: graceful` + `timeout-per-shutdown-phase: 25s` +
`preStop: sleep 5` + `terminationGracePeriodSeconds: 40`. No SIGTERM o Spring para de aceitar
requests, o listener termina a mensagem corrente e sai do grupo antes do kill; o `preStop` cobre
a janela em que o pod saiu do endpoints mas o kube-proxy ainda roteia. Sem isso, cada rolling
update dispara rebalance e reprocessa mensagens em voo (o preço do at-least-once).

**HPA:** escala por CPU (request é a base do percentual). `maxReplicas: 5` com 3 partições é de
propósito: mostra o teto do consumidor Kafka (no máximo uma partição por instância; pods 4 e 5
sobem por CPU e ficam ociosos). `metrics-server` no k3d precisa de `--kubelet-insecure-tls`.

**Imagem:** multi-stage (Maven resolve fora, Docker só empacota o jar em camadas: dependencies
muda raro, application a cada commit), usuário não-root. Tag = commit curto, não `latest`
(`kubectl describe` conta qual versão roda; rollback = trocar tag). `imagePullPolicy:
IfNotPresent` + mesma tag = pod roda imagem velha (reimporte e recrie o pod).

**Docker:** volumes nomeados (Postgres mantém dados entre `up/down`), `down -v` apaga; limites de
memória (`mem_limit`) para caber em 8 GB; `exec -T` para heredoc/pipe.

---

# Parte 11 — CI/CD

**Jenkins (praticado):** pipeline declarativo com stages `Front` -> `Testes` -> `Segredos` ->
`SAST` -> `Pacote` -> `Imagem Docker` -> `Imagem segura` -> `Deploy no k3d` -> `Smoke test`.
`DEPLOY` como parâmetro (build sempre roda; publicar é sob demanda), `disableConcurrentBuilds`,
`junit` publicando o relatório mesmo com falha, tag = commit curto, `rollout status` falha o build se
o pod não subir, smoke test via `port-forward` (Service ClusterIP não tem IP público).

**DevSecOps no pipeline:** três classes, três ferramentas: gitleaks (segredo commitado), Semgrep
(SAST: padrão inseguro no código Java/TS) e Trivy (dependência/SO da imagem). Report-only primeiro
(`SEGURANCA_BLOQUEIA=false`) porque baseline tem ruído (falso positivo e CVE sem correção aplicável);
bloquear de cara ensina o time a ignorar o pipeline. Exit code importa: Trivy usa 1 para achado **e**
para erro de scan, então `--exit-code 2` separa os dois e um FATAL não passa como relatório; o banco
de vulnerabilidades fica em volume de cache (~1 GB), senão cada build baixa tudo de novo.

**Por que CI e não só comandos na mão:** a ordem vira código e falha cedo: se o teste quebra,
nada é publicado. É a mesma sequência que já rodávamos manualmente.

**Bitbucket Pipelines:** equivalente em YAML (`ci/bitbucket-pipelines.yml`) — imagem Docker,
steps, serviços (docker), branches. O conceito é o mesmo: pipeline como código no repositório.

**Spinnaker:** orquestração de **deploy** (não de build): pipelines multi-conta/multi-cluster,
canário (10% -> análise -> 100%), rollback, aprovação manual, integração com Jenkins como gatilho.
Jenkins = build/test/artefato; Spinnaker = promoção do artefato entre ambientes com segurança.

**Boa prática de tag:** artefato imutável por commit. `latest` esconde a versão e engana o
`IfNotPresent`.

---

# Playbook relâmpago (pergunta -> resposta em uma frase)

- **Kafka garante exactly-once?** Não: entrega at-least-once (ou at-most-once); efeito exactly-once se constrói com consumidor idempotente.
- **O que decide a partição?** A chave da mensagem; mesma chave = mesma partição = ordem.
- **Ordem global?** Só por partição; para ordem global seria 1 partição (perde paralelismo).
- **O que é LAG?** Fim do log menos o offset commitado do grupo.
- **Reentrega técnica x duplicata de negócio?** Mesma posição no Kafka x mesmo evento reenviado pelo ERP com offset novo.
- **Por que unique (partição, offset)?** É a identidade técnica da mensagem; reentrega não cria linha.
- **Por que hash_body + status 3?** Identifica o mesmo conteúdo de negócio; só deduplica se o anterior deu sucesso.
- **Por que status 5 e não DELETE?** Auditoria: nada é apagado; o reenvio fica registrado como duplicado.
- **Por que retry bloqueante?** Preserva a ordem por chave; o custo é head-of-line blocking.
- **Por que DLT?** Não travar a partição para sempre nem descartar em silêncio; evidência para reprocessar.
- **Por que commitRecovered?** Confirmar o offset só depois que a DLT aceitou; senão a recuperação repete.
- **Por que REQUIRES_NEW no status 4?** A transação original morreu no rollback; e o lock da unique travaria o INSERT novo.
- **Por que não capturar a unique e continuar?** No Postgres o erro aborta a transação.
- **Por que saldo + ledger?** Saldo é cache rápido; ledger é a verdade auditável; reconciliar SUM x saldo.
- **Por que FOR UPDATE se o Kafka tem ordem?** Ordem é por chave; mesmo produto pode vir de chaves diferentes.
- **Por que ordem de produto_id no multi-item?** Evitar deadlock entre eventos concorrentes.
- **Por que CHECK não protege saldo negativo?** A regra depende da flag de outra tabela: valida no handler.
- **Por que Flyway?** Schema versionado e imutável; banco antigo usa baseline; correção é V(n+1).
- **Por que baseline-on-migrate?** Marcar a V1 como aplicada num banco que já existia, sem reexecutar.
- **Por que HMAC não pode virar hash?** A aplicação precisa do segredo original para assinar; senha nunca precisa voltar.
- **Por que BCrypt?** Salt + custo: força bruta caro e hashes diferentes para a mesma senha.
- **Por que o console não assina o webhook?** Não conhece o segredo da integração (mascarado de propósito); a API assina.
- **Por que headers além da chave?** `split("_")` quebra com "_" no nome; header carrega o valor exato.
- **Por que porta-forward no smoke test?** Service ClusterIP só é acessível dentro do cluster.
- **Por que tag de commit?** Correlaciona pod e commit; `latest` esconde versão.
- **Por que HPA 5 com 3 partições?** Mostrar o teto do consumidor Kafka (sobra pod ocioso).
- **Health UP e negócio degradado?** Health não olha Kafka; olhe LAG, DLT e status 4.
- **Counter x gauge?** Acumulado (Δ/Δt no painel) x instantâneo (LAG, status por 5 s).
- **Erro cru no response?** Classifique na origem e mande a exceção para o log: banco não é lugar de stack trace.
- **Por que não tag empresa na métrica?** Cardinalidade: cada combinação vira série cobrada.
