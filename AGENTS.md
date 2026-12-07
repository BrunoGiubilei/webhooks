# AGENTS.md — instruções para qualquer agente de IA neste projeto

> Lido automaticamente pelo OpenCode e por vários outros agentes. O Claude Code lê o `CLAUDE.md`, que aponta para este arquivo.
> **Antes de qualquer coisa, leia `docs/HANDOFF.md`** (estado atual e próximo passo) e depois `docs/ENTREVISTA.md` (por que este projeto existe).

## O que é este projeto

Projeto de **estudo prático** do Bruno (dev com 15+ anos, Java backend, filas de webhook, integrações ERP/Protheus, Python/Streamlit) para se preparar para uma **entrevista técnica de Desenvolvedor Back end Java Sênior** (FCamara/Certsys, via Gupy, remota). Prazo para fazer a entrevista: **29/12/2026**.

O objetivo NÃO é entregar um produto. É o Bruno **aprender fazendo** o que a vaga pede e conseguir **explicar com segurança** cada decisão. Ele conhece a teoria de Kafka, mas nunca usou na prática; também são lacunas Spring Boot, JUnit/Mockito, GCP, Dataflow, Spanner, Datadog e Kubernetes.

O sistema: receptor de webhooks (Spring Boot) que valida assinatura HMAC-SHA256, publica no Kafka com chave `empresa_erp_evento`, e um consumidor idempotente que registra cada evento em PostgreSQL (tabela `webhook`, status 1–5). É uma reimplementação com Kafka do sistema que ele construiu na UP Vendas (tabela como fila + daemon + FIFO + flock).

## Como ajudar o Bruno (importante)

- **Idioma:** português do Brasil.
- **Estilo:** prático, **passo a passo**, com comandos de terminal que ele possa copiar. Ele usa **Linux Mint, LazyVim (Neovim) e terminal; sem IDE pesada.**
- **Um passo por vez.** Dê o passo, peça a saída/resultado, interprete com ele, só então avance. Ele costuma colar a saída dos comandos.
- **Explique o porquê**, sempre ligando ao que pode ser perguntado na entrevista (trade-offs, o que dizer em voz alta). No fim de cada etapa, dê "como contar isso na entrevista".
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
│   ├── ENTREVISTA.md            <- vaga, história UP Vendas, comparação com Kafka, respostas-chave
│   └── COMANDOS.md              <- comandos de terminal de cada tarefa
├── docker-compose.yml           <- Kafka (apache/kafka:3.9.0) + Postgres 16
├── db/init/01-webhook.sql       <- criação da tabela webhook (roda só na 1ª criação do volume)
├── scripts/testar-webhooks.sh   <- 6 cenários de teste via curl
├── pom.xml / mvnw / .mvn
└── src/
    ├── main/java/dev/bruno/webhookreceiver/
    │   ├── WebhookReceiverApplication.java
    │   ├── KafkaConfig.java          (tópicos "webhooks"/"webhooks-dlt", 3 partições; DefaultErrorHandler)
    │   ├── WebhookController.java    (POST /webhooks; HMAC; publica no Kafka)
    │   ├── WebhookListener.java      (@KafkaListener; delega ao processador)
    │   ├── ProcessadorWebhook.java   (@Service @Transactional; idempotência; status 2/3/5)
    │   ├── RegistradorFalha.java     (status 4 em REQUIRES_NEW, chamado pelo recoverer)
    │   ├── WebhookProperties.java    (@ConfigurationProperties("webhook") validado)
    │   ├── ResultadoWebhook.java     (enum do resultado: sucesso/reentrega/duplicado/falha)
    │   ├── MetricasWebhook.java      (counter webhook.eventos{resultado})
    │   ├── AssinaturaHmac.java       (HMAC compartilhado com o console)
    │   └── api/                     (API do console: eventos, DLT e simulacao)
    ├── main/resources/application.yml
    ├── main/resources/application-local.yml (perfil local: show-details e endpoint prometheus)
    ├── test/java/dev/bruno/webhookreceiver/ (WebhookControllerTest, ProcessadorWebhookTest,
    │                                          MetricasWebhookTest, SegredoServiceTest, api/, transacao/)
    └── scripts/simular-carga.py, scripts/painel.py, scripts/plataforma/ (venv em .venv, Streamlit + API)
```

O `db/init` tem `01-webhook.sql` (tabela `webhook`) e `02-cliente.sql` (segredo HMAC por empresa/ERP).

## Convenções

- Mensagens de commit: **imperativo, específicas, sem acento**, um commit por ideia (ex.: `Segredo HMAC configuravel via webhook.segredo (env WEBHOOK_SEGREDO)`).
- Nomes de domínio em português (empresa, erp, evento, assinatura, chave). Classes de infraestrutura seguem o padrão Spring.
- **Nunca commitar segredo real.** O valor `troque-isto` é apenas padrão de desenvolvimento; produção usa a variável de ambiente `WEBHOOK_SEGREDO`.
- `app.log`, `target/` ficam no `.gitignore`.
- Testes: `./mvnw test`. Depois de qualquer mudança no fluxo, rodar também `./scripts/testar-webhooks.sh` com a app no ar.
