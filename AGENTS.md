# AGENTS.md — instruções para qualquer agente de IA neste projeto

> Lido automaticamente pelo OpenCode e por vários outros agentes. O Claude Code lê o `CLAUDE.md`, que aponta para este arquivo.
> **Antes de qualquer coisa, leia `docs/HANDOFF.md`** (estado atual e próximo passo) e depois `docs/ESTUDOS.md` (conceitos praticados e anotações de estudo).

## O que é este projeto

Projeto de **estudo prático** do Bruno (dev com 15+ anos, Java backend, filas de webhook, integrações ERP, Python/Streamlit), usado como **centralizador de estudos de ferramentas de backend**: Kafka, Spring Boot, PostgreSQL, Kubernetes, CI/CD, GCP e observabilidade.

O objetivo NÃO é entregar um produto. É o Bruno **aprender fazendo** e conseguir **explicar com segurança** cada decisão. Ele conhece a teoria de Kafka, mas nunca a usou na prática; também estuda Spring Boot, JUnit/Mockito, GCP, Dataflow, Spanner, Datadog e Kubernetes.

O sistema: receptor de webhooks (Spring Boot) que valida assinatura HMAC-SHA256, publica no Kafka com chave `empresa_erp_evento`, e um consumidor idempotente que registra cada evento em PostgreSQL (tabela `webhook`, status 1–5). É uma reimplementação com Kafka do sistema que ele construiu no sistema legado (tabela como fila + daemon + FIFO + flock).

## Como ajudar o Bruno (importante)

- **Idioma:** português do Brasil.
- **Estilo:** prático, **passo a passo**, com comandos de terminal que ele possa copiar. Ele usa **Linux Mint, LazyVim (Neovim) e terminal; sem IDE pesada.**
- **Um passo por vez.** Dê o passo, peça a saída/resultado, interprete com ele, só então avance. Ele costuma colar a saída dos comandos.
- **Explique o porquê**, sempre ligando à teoria por trás da prática (trade-offs, o que dizer em voz alta). No fim de cada etapa, dê "como explicar isso".
- **Seja honesto sobre erros e limites.** Se um comando que você passou falhou, assuma, corrija e explique a causa (já aconteceu: `docker compose exec` com heredoc precisa de `-T`; recuo errado no YAML).
- **Não pule etapas nem refatore o que já funciona** sem motivo. Cada etapa termina com teste/verificação e **commit pequeno**.
- Não invente o estado do projeto: se precisar ver um arquivo, peça `cat` ou leia a pasta.
- Ele não precisa de avisos genéricos repetidos; foque em ensinar.

## Ambiente (já pronto e funcionando)

- Linux Mint, 8 GB de RAM (cuidado com memória: Kafka e Postgres no Docker com limites).
- Java 21 via SDKMAN, Maven wrapper (`./mvnw`), Docker (usuário no grupo `docker`), Neovim >= 0.11 com LazyVim + `lang.java` (jdtls).
- Pasta do projeto: `~/estudo/webhooks` — pacote `dev.bruno.webhookreceiver`.

## Estrutura

```
webhooks/
├── AGENTS.md / CLAUDE.md        <- este arquivo (e o ponteiro para o Claude Code)
├── docs/
│   ├── HANDOFF.md               <- estado atual, decisões, próximo passo (LEIA PRIMEIRO)
│   ├── ESTUDOS.md               <- história do sistema legado, comparação com Kafka, GCP, observabilidade, respostas-chave
│   └── COMANDOS.md              <- comandos de terminal de cada tarefa
├── docker-compose.yml           <- Kafka (apache/kafka:3.9.0) + Postgres 16
├── scripts/testar-webhooks.sh   <- 6 cenários de teste via curl
├── pom.xml / mvnw / .mvn
└── src/
    ├── main/java/dev/bruno/webhookreceiver/
    │   ├── WebhookReceiverApplication.java
    │   ├── KafkaConfig.java          (tópicos "webhooks"/"webhooks-dlt", 3 partições; DefaultErrorHandler)
    │   ├── WebhookController.java    (POST /webhooks; HMAC delegado ao ServicoRecebimento)
    │   ├── ServicoRecebimento.java   (resolve segredo, confere/gera HMAC, publica no Kafka)
    │   ├── UsuarioDetalhesService.java (login do console lendo usuario do banco)
    │   ├── UsuarioSeeder.java        (admin/operador iniciais se a tabela estiver vazia)
    │   ├── IdentificacaoEvento.java  (empresa/erp/evento dos headers, fallback para a chave)
    │   ├── WebhookListener.java      (@KafkaListener; delega ao processador)
    │   ├── ProcessadorWebhook.java   (@Service @Transactional; idempotência; status 2/3/5)
    │   ├── DespachanteEventos.java   (roteia o evento para o handler pelo código)
    │   ├── ProcessadorEstoque.java   (handler ESTOQUE: lock, ledger, saldo, flag de negativo)
    │   ├── MovimentadorEstoque.java  (nucleo compartilhado de movimento: lock, ledger, saldo)
    │   ├── ProcessadorProdutos.java / ProcessadorNotaFiscal.java / ProcessadorVendas.java
    │   │                            (handlers dos eventos de negocio)
    │   ├── RegistradorFalha.java     (status 4 em REQUIRES_NEW, chamado pelo recoverer)
    │   ├── WebhookProperties.java    (@ConfigurationProperties("webhook") validado)
    │   ├── ResultadoWebhook.java     (enum do resultado: sucesso/reentrega/duplicado/falha)
    │   ├── MetricasWebhook.java      (counter webhook.eventos{resultado})
    │   ├── AssinaturaHmac.java       (HMAC compartilhado com o console)
    │   └── api/                     (API do console: eventos, DLT, simulacao, envio, integracoes, clientes finais e cadastros)
    ├── main/resources/application.yml
    ├── main/resources/application-local.yml (perfil local: show-details e endpoint prometheus)
    ├── main/resources/db/migration/  (Flyway: V1 = schema que existia antes, V2 = modelo ERP vivo)
    ├── test/java/dev/bruno/webhookreceiver/ (WebhookControllerTest, ProcessadorWebhookTest,
    │                                          MetricasWebhookTest, SegredoServiceTest, api/, transacao/)
    └── scripts/simular-carga.py, scripts/painel.py (venv em .venv, Streamlit)
plataforma-web/                  <- SPA React+TS do console (substituiu o Streamlit)
```

O schema é versionado pelo Flyway em `src/main/resources/db/migration/`: `V1__schema_inicial.sql` documenta o passado (`webhook` + `cliente`) e `V2__modelo_erp.sql` cria o modelo vivo (empresa, erp, evento, usuario, deposito, produto, estoque, movimentacao) com backfill e seeds. `V3__pedido_venda.sql` adiciona pedido/itens, `V4__integracao.sql` renomeia a antiga tabela `cliente` para `integracao` (credencial da integração empresa/ERP com segredo HMAC, não o cliente final do pedido) e `V5__cliente_final.sql` cria o cadastro de cliente final por empresa com `pedido.cliente_id` (o texto `pedido.cliente` continua como snapshot). O `docker-compose.yml` não monta mais `db/init`.

## Convenções

- Mensagens de commit: **imperativo, específicas, sem acento**, um commit por ideia (ex.: `Segredo HMAC configuravel via webhook.segredo (env WEBHOOK_SEGREDO)`).
- Nomes de domínio em português (empresa, erp, evento, assinatura, chave). Classes de infraestrutura seguem o padrão Spring.
- **Nunca commitar segredo real.** O valor `troque-isto` é apenas padrão de desenvolvimento; produção usa a variável de ambiente `WEBHOOK_SEGREDO`.
- **Planos de trabalho ficam versionados no repositório**: sempre salvar em `docs/PLANO-<assunto>.md`
  (nunca em `~/.opencode/plan/`, que não é versionado). Ao concluir uma fase do plano, marcar no
  próprio arquivo ou registrar no `docs/HANDOFF.md`.
- `app.log`, `target/` ficam no `.gitignore`.
- Testes: `./mvnw test`. Depois de qualquer mudança no fluxo, rodar também `./scripts/testar-webhooks.sh` com a app no ar.
