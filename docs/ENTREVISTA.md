# ENTREVISTA — contexto da vaga e roteiro de respostas

## A vaga
Desenvolvedor(a) Back end Java **Sênior**, remota, FCamara em parceria com a Certsys, via Gupy. Etapas: cadastro, entrevista R&S, **técnica (a próxima)**, CV ao cliente, entrevista com cliente, proposta, contratação. Prazo para fazer a entrevista: 29/12/2026.

**Stack:** GCP, Java, Python, Dataflow, Kafka, MySQL, Spanner, Datadog, SQL complexo, CI/CD (Jenkins, Bitbucket, Spinnaker), Docker/Kubernetes, REST/JSON, métodos ágeis.

**Pontos fortes do Bruno:** 15+ anos de dev, Java backend, sistema de webhooks em produção (UP Vendas), integrações ERP (Protheus, Bling), Python/Streamlit/PostgreSQL, SQL.
**Lacunas (conhece a teoria, sem prática):** Kafka (em andamento neste projeto), Spring Boot, JUnit/Mockito (em andamento), e fracos em GCP, Dataflow, Spanner, Datadog, Kubernetes.

## História principal: sistema de webhooks da UP Vendas

- Servlet REST recebe o POST, valida assinatura HMAC-SHA256 do body (um timestamp no body torna cada assinatura única) e grava na tabela `webhook` (PostgreSQL) com cliente, tipo de evento (PRODUTOS/ESTOQUE/VENDAS/NOTA FISCAL) e ERP (PROTHEUS/BLING...).
- Status: 1 pendente, 2 iniciado, 3 sucesso, 4 erro, 5 cancelado (duplicado). Nada é apagado; request e response ficam na tabela. Retentativa com coluna de agendamento.
- Um `.jar` (daemon) em outra VM, acionado por cron/.service a cada minuto: `--verificar-fila` busca pendentes e dispara `--processar-webhook` via FIFO com chave composta `fifo_empresa_erp_evento` (ordem por chave). Concorrência por `flock`; um "lixeiro" na query de pendentes devolve à fila eventos presos em status 2. Monitoramento com Streamlit.

**Pontos que o entrevistador pode cutucar (preparar resposta honesta):**
- `flock` só vale em uma máquina -> evolução: `SELECT ... FOR UPDATE SKIP LOCKED` ou Kafka (é o que este projeto demonstra).
- Critério do lixeiro: só tempo, ou também verificava se o worker estava vivo?
- Limite de tentativas / poison message (hoje: DLQ no item 3).
- Ordem ao devolver um evento antigo à fila.

## Comparação UP Vendas x Kafka

| UP Vendas | Este projeto (Kafka) |
|---|---|
| Tabela `webhook` como fila | Kafka como fila (buffer, ordem, entrega) |
| FIFO por chave `fifo_empresa_erp_evento` | Chave da mensagem -> mesma partição -> ordem por chave |
| `flock` (só uma máquina) | Consumer group: partições divididas entre instâncias |
| "Lixeiro" para eventos presos em status 2 | Rebalance + reentrega automática (offset não confirmado) |
| Status 5 (duplicado) | Consumidor idempotente (+ unique por partição/offset) |
| Retentativa com coluna de agendamento | Retry com backoff / tópico de retry |
| Eventos com erro parados | DLQ (`webhooks-dlt`) + status 4 |
| Tabela = fila + estado | Tabela = só registro, status e idempotência |

Conceitos: tópico/partição ≈ chave composta; offset por consumer group x status por mensagem; consumer group = aplicações diferentes lendo o mesmo fluxo (ou instâncias dividindo a carga), não "um consumidor por chave".

## Respostas-chave já construídas

**At-least-once (experimento feito):** "Derrubei o consumidor com `kill -9` no meio do processamento. O grupo ficou com LAG 1 porque o offset só é confirmado depois que o listener termina. Ao subir de novo, a mesma mensagem voltou com o mesmo offset. É at-least-once: não perde mensagem, mas pode duplicar. Por isso o consumidor precisa ser idempotente — no meu sistema da UP Vendas isso era o status 5."

**Por que existe a tabela, se o Kafka já garante tanta coisa:** "O Kafka garante entrega, ordem por partição e reentrega, mas offset e efeito colateral não são atômicos. A idempotência do efeito é responsabilidade do consumidor. Uso uma tabela com constraint única por (partição, offset), na mesma transação do processamento: isso me dá idempotência real, status por mensagem, auditoria e reprocessamento seletivo — o que o Kafka sozinho não dá (ele só sabe até que offset o grupo leu)."

**Dois tipos de duplicata:** (1) reentrega técnica do Kafka -> mesma partição + mesmo offset -> `UNIQUE` + `ON CONFLICT DO NOTHING`; (2) duplicado de negócio (ERP reenvia o mesmo evento) -> offsets diferentes -> `hash_body` + status 3 -> grava como status 5. Só conta como duplicado se o anterior teve sucesso.

**Outras formas de idempotência:** operação naturalmente idempotente (upsert), chave de dedup em Redis com TTL, tabela "inbox" relacional (a escolhida).

**Dual write e outbox:** gravar no banco E publicar no Kafka em operações separadas pode divergir (dual write). O padrão é o **outbox**: gravar o evento numa tabela na mesma transação e um processo publicar no Kafka. No desenho atual o controller só escreve no Kafka e o consumidor só escreve no banco, então não há dual write.

**Retry bloqueante x tópico de retry:** bloqueante (backoff no consumidor) preserva a ordem por chave mas segura a partição; tópico de retry libera a partição mas perde a ordem. Na UP Vendas a ordem por chave era requisito.

**Mensagem envenenada (retry + DLQ + status 4, implementado):** "Uma mensagem que sempre falha não pode travar a partição para sempre nem ser descartada em silêncio. Configurei `DefaultErrorHandler` com `FixedBackOff` de 1 s e 2 retries — retry bloqueante, que preserva a ordem por chave mas paga head-of-line blocking. Esgotadas as tentativas, o `DeadLetterPublishingRecoverer` publica em `webhooks-dlt` com a mesma chave e headers de origem (tópico, partição, offset, exceção). O offset só é confirmado **depois** que a DLT aceita a mensagem (`commitRecovered`), então não há perda: no pior caso duplica na DLT. No banco, gravo status 4 com `tentativas` e a exceção em `response`, em uma transação `REQUIRES_NEW` — a transação original deu rollback e a linha não existe mais; além disso, gravar de dentro do `catch` daria deadlock no lock da unique `(partição, offset)`."

**Por que a DLQ não é a solução final:** a mensagem na DLT ainda precisa de um caminho de reprocessamento (script/consumidor administrativo que reinsere no tópico principal depois da correção). A DLT é um "estacionamento com evidência", não um lixo. Além disso, mensagem inválida por regra de negócio deveria ser classificada como não-retentável (`addNotRetryableExceptions`) e ir direto para a DLT, em vez de gastar retries.

**Teste unitário com Mockito:** `@Mock KafkaTemplate`, `verify(kafka).send("webhooks", "empresaX_PROTHEUS_VENDAS", body)`; assinatura inválida: 401 e `verifyNoInteractions(kafka)`. Limitação: o teste usa o próprio `hmacSha256` do código; um teste mais forte compara com um valor gerado por fora (`openssl`).

**SQL avançado já usado:** índice parcial `WHERE status IN (1, 4)`; `INSERT ... ON CONFLICT ... RETURNING`; `INSERT ... ON CONFLICT ... DO UPDATE` (acumulando `tentativas` no status 4); `EXISTS`; constraint `CHECK`.

## GCP (mapeado para este projeto)

**Pub/Sub x Kafka, em uma frase:** "Mesmo problema, modelos diferentes: o Kafka me dá controle posicional (offset por partição) e ordem por partição ao custo de operar o cluster; o Pub/Sub me dá ack individual por mensagem e escala automática ao custo de perder controle posicional. Os dois exigem consumidor idempotente."

| | Kafka (aqui) | Pub/Sub |
|---|---|---|
| Progresso | offset por partição, commit do consumidor | ack por mensagem, sem offset |
| Reentrega | offset não comitado | `ackDeadline` estourado (padrão 10 s) |
| Ordem | por partição (chave `empresa_erp_evento`) | por *ordering key* na subscription |
| DLQ | `DeadLetterPublishingRecoverer` + `commitRecovered` | dead letter topic na subscription (`maxDeliveryAttempts`) |
| Métrica de atraso | LAG | `num_undelivered_messages`, `oldest_unacked_message_age` |

**Idempotência migrando para Pub/Sub:** `messageId` cobre **reentrega** (mesmo ID quando o Pub/Sub reenvia), então `UNIQUE (message_id)` + `ON CONFLICT DO NOTHING` substitui `UNIQUE (partição, offset)`. Mas **duplicata de publicação gera `messageId` diferente** (publisher republicou após perder a confirmação) — logo a segunda camada (`hash_body` + status 3 -> 5) continua necessária. Mesma separação de "duplicata técnica x duplicata de negócio".

**Dataflow (Beam):** é processamento de fluxo, não fila. `Pipeline -> PCollection -> PTransform`; o mesmo código roda batch (bounded) e streaming (unbounded) trocando o source; autoscaling de workers. Evento atrasado é tratado com **windowing por event time** + **`withAllowedLateness` e trigger** — sem lateness o dado atrasado é descartado na janela fechada. Beam deduplica por `messageId` ao ler Pub/Sub (via `PubsubIO`), mas sem garantia de janela ilimitada. Só vale a pena quando a necessidade é agregação com janela de tempo, join de fluxos ou reprocessamento histórico.

**Spanner:** o diferencial é o **TrueTime** -> *external consistency* (serializável global) entre regiões. `PRIMARY KEY` obrigatória, interleaving de tabela filha (não resolve hotspot), leituras `strong`/`stale`/`read-only` (snapshot sem lock). **Risco:** chave monotônica (`BIGSERIAL`, timestamp) concentra as escritas na última faixa de chave = hotspot — o mesmo fenômeno da partição quente no Kafka (aqui a partição 1 ficou com 0 mensagens e a 0 com 62). **Mitigação:** prefixo de hash/shard (`empresa_id` + hash, ou sequence `BIT_REVERSED_POSITIVE`), pagando com índice secundário para busca por `id`. Para domínio single-region e volume moderado, Postgres resolve — só troco com requisito concreto.

## Datadog / observabilidade (praticado)

**Encanamento:** app -> `/actuator/prometheus` (OpenMetrics, via `micrometer-registry-prometheus`) -> coletor -> painel. No Datadog: `micrometer-registry-datadog` -> Agent (DogStatsD) -> Datadog. O Agent é quem fala com a internet; a aplicação nunca precisa de saída externa.

**Quatro pilares:** métricas (números no tempo), logs (texto estruturado, caro em volume), APM/traces (`-javaagent` instrumenta HTTP/JDBC/Kafka sem código), monitores (regra sobre métrica/log). `trace_id` no MDC é o que liga log a trace.

**O que monitorar aqui, em ordem:** LAG por partição (consumidor travado/lento); taxa de status 4 por empresa (falha de negócio); tamanho e crescimento da DLT (incidente silencioso: nada falha e o evento morreu); p99 do processamento (estoura `max.poll.interval.ms` -> rebalance); taxa de rebalance; taxa de status 5 (duplicata). "Health UP não é negócio saudável": consumidor em retry com LAG crescendo é readiness UP e negócio degradado.

**Métricas de infraestrutura x de negócio:** Micrometer já publica as do cliente Kafka (`kafka.consumer.fetch.manager.records.lag`, rebalance, latência HTTP por `uri` template). O que **só a aplicação sabe** é `webhook.eventos{resultado="sucesso|duplicado|falha|reentrega"}` — counter incrementado **depois do commit** (dentro da transação contaria evento que sofreu rollback).

**Counter x gauge x tag:** counter é cumulativo (painel deriva `Δ/Δt`); gauge é instantâneo (LAG, memória); tag é dimensão e cada combinação vira série cobrada — por isso `resultado`/`status` sim, `empresa` não (empresa vai para log/dashboard de negócio).

**Prática feita:** simulador com HMAC em Python (`scripts/simular-carga.py`: taxa, threads, % duplicado, % falha) e painel Streamlit (`scripts/painel.py`) lendo o endpoint a cada 2 s. Carga de 15 req/s com 10% de falha mostrou `eventos/s 7.8` e `falhas/min 39` — e cada falha bloqueia a partição ~3 s (head-of-line blocking do retry bloqueante, agora visível em número). Medição de capacidade: o consumidor acompanha ~200 req/s; a partir de ~600 req/s (16 threads) o LAG cresce e drena quando a carga para. Cenários guiados em `scripts/cenarios.sh`.

**Leitura de painel (erro comum):** janela fixa com escala variável esconde um teste pequeno depois de um pico grande — 600 req/s achata 6 eventos. O que se faz no mercado: recortar a janela para o período do incidente e anotar o evento (deploy marker). Aqui: janela em segundos + `app-cenario.marco`, que zera o histórico a cada cenário. E lembrar: `TRUNCATE` no banco não zera counter do Micrometer — métrica não volta atrás, banco sim.

**LAG do cliente não serve para diagnosticar consumidor travado:** `records-lag-max` é calculado **durante o fetch**. Consumidor preso no backoff do retry (ou em rebalance, ou com `poll` lento) não faz fetch e o gauge **congela no último valor** — exatamente no momento em que o LAG importa. A verdade é `log-end-offset − offset commitado`, lida no **broker** (`AdminClient.listOffsets` + `listConsumerGroupOffsets`, aqui em `MetricasKafka`, gauge `webhook.lag.broker{partition}` + `webhook_lag_broker_mensagens`). É o que a integração de Kafka do Datadog faz por baixo. Frase pronta: *"se o lag do broker sobe e o do cliente está reto, o consumidor está travado, não a fila vazia"*.

**Consistência counter x gauge:** o counter (`webhook.eventos{resultado}`) diz o que a aplicação **contou**; o gauge `webhook.status{status}` diz o que o **banco tem** (`GROUP BY status` a cada 5 s). O painel plota os dois na mesma unidade (Δ/Δt) e eles devem andar colados: counter de falha 34 = 34 linhas status 4 = 34 mensagens na DLT (medido no cenário 4). Divergência é bug de instrumentação ou de commit — é a checagem que pega "métrica registrada dentro da transação que sofreu rollback". Detalhe que engana: o counter é raspado a cada 2 s e o gauge só muda a cada 5 s, então as taxas **instantâneas** divergem por amostragem; compare média móvel, não ponto a ponto.

**Nome de métrica tem convenção:** no OpenMetrics `_total` é **reservado a counter**. Um gauge chamado `webhook.lag.broker.total` é exportado como `webhook_lag_broker` (Micrometer remove o sufixo), colidindo com o gauge por partição — resultado: as séries por partição **sumiam** do `/actuator/prometheus` e o painel lia zero. Nomear `webhook.lag.broker.mensagens` resolveu. Vale como história de debugging: *"a métrica não aparecia porque o nome colidia; olhei a exposição do endpoint, não o código"*.

**Custo de mensagem envenenada, medido:** com retry bloqueante (`FixedBackOff(1000, 2)`), cada evento que falha custa **~2,3 s** de partição parada (2 backoffs + DLT + status 4 em `REQUIRES_NEW`). Um backlog de 966 eventos com 36% de falha levou **13 min** (~1,2 msg/s) — a conta `348 × 2,3 s ≈ 13 min` fecha. Consequência de desenho: com uma chave quente, toda a fila daquela chave espera; com 3 partições, as outras duas seguem. É o argumento honesto contra retry bloqueante — e a razão de existir a DLT. Também é o at-least-once aparecendo: app parada com LAG > 0 = ao subir, reprocessa (idempotência cobre).

## Ainda a preparar (itens 4 e 5 do plano)
- ~~SQL complexo~~, ~~Spring Boot~~, ~~GCP~~ e ~~Datadog~~: feitos e registrados acima.
- Kubernetes: Deployment, Service, probes (liveness/readiness), HPA, ConfigMap/Secret; como o consumer group escala com réplicas até o nº de partições.
- CI/CD: Jenkins (pipeline), Bitbucket, Spinnaker (deploy), Docker.
- Playbook final de perguntas e respostas + simulado.
