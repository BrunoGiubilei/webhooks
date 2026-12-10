# Plano — endurecimento do receptor (assinatura, entrega, DevSecOps)

> Origem: revisão de três pontos levantados por outro agente (10/12/2026), validados no código.
> Regra deste plano: uma fase por vez, cada uma termina com teste + commit pequeno.
> Itens marcados `[ ]` viram `[x]` quando concluídos.

## Visão geral

| # | Item | Risco | Esforço | Ordem |
|---|---|---|---|---|
| A | Assinatura HMAC não cobre headers (empresa/ERP/evento) nem timestamp | Integridade: permite efeito de domínio indevido | Médio | 1 |
| B | `kafka.send` ignorado: 202 mesmo se a entrega falhar | Perda silenciosa de evento | Baixo | 2 |
| C | Pipeline sem varredura de segurança | Processo (não corrige bug) | Baixo | 3 |

Evidências no código (hoje):
- A: `AssinaturaHmac.assinar(segredo, body)` (só body); headers lidos em `WebhookController.receber`.
- B: `ServicoRecebimento.publicar` descarta o `CompletableFuture` de `kafka.send`.
- C: `Jenkinsfile` tem só Front → Testes → Pacote → Imagem → Deploy → Smoke.

---

## Fase A — assinatura cobre headers + timestamp (v2)

### Problema
Quem captura uma requisição válida pode trocar `X-Evento` (e `X-Empresa`/`X-Erp` quando o par cai no
segredo global) e a assinatura continua válida. A deduplicação usa
`(empresa, erp, evento, hash_body)` (`ProcessadorWebhook`), então o evento trocado entra como novo
(status 2) e é roteado para outro handler. Sem timestamp também não há defesa contra replay.

### Decisão de desenho
Assinar um conteúdo canônico, com versão explícita para não quebrar o contrato do ERP de uma vez:

```
v2 = HMAC-SHA256(segredo, empresa + "\n" + erp + "\n" + evento + "\n" + timestamp + "\n" + body)
```

- `timestamp` = epoch em segundos, header `X-Timestamp`. Janela de tolerância (ex. 300 s) rejeita replay.
- Delimitador `\n` é seguro: header HTTP não pode conter CR/LF, e o body vai por último (sem ambiguidade).
- `X-Signature-Version: v2`. Durante a transição, aceitar `v1` (só body) por configuração
  `webhook.assinatura.aceitar-v1`, para não derrubar integração antiga no mesmo deploy.
- O caminho do console (`ServicoRecebimento.enviar`) assina no servidor com a mesma função: acompanha a
  mudança sem o usuário saber do segredo.

### Passos
- [x] A1. `AssinaturaHmac`: adicionar `assinar(segredo, empresa, erp, evento, timestamp, body)`; manter o
      método antigo (usado por v1 e por testes) marcado como legado.
- [x] A2. `WebhookProperties`: novo record `Assinatura(boolean aceitarV1, @Min(1) long janelaSegundos)` +
      defaults no yml (`webhook.assinatura.*`).
- [x] A3. `ServicoRecebimento.receber`: recebe `timestamp` e `versao`; valida janela (401 se fora),
      calcula v2 (ou v1 se aceitarV1); `enviar` gera `timestamp = agora` e assina v2.
- [x] A4. `WebhookController`: `@RequestHeader("X-Timestamp")` e `@RequestHeader(value =
      "X-Signature-Version", defaultValue = "v1")`; mapear janela inválida para 401 (mesma resposta de
      assinatura inválida, para não vazar qual falhou).
- [x] A5. `Resultado` ganha `ASSINATURA_EXPIRADA` (ou reaproveitar `ASSINATURA_INVALIDA`) mantendo o 401.
- [x] A6. Testes (`ServicoRecebimentoTest`, `WebhookControllerTest`):
      trocar `evento`/`empresa` mantendo a assinatura → 401; timestamp velho → 401; v2 válida → 202;
      v1 aceito só com a flag ligada.
- [x] A7. Atualizar quem calcula HMAC no cliente: `scripts/testar-webhooks.sh` (openssl) e qualquer
      script/simulador que monte a assinatura na mão. `SimulacaoServico` passa pela API, não muda.
- [x] A8. Documentar o contrato v2 em `docs/COMANDOS.md` (exemplo de curl com timestamp e header).

### Concluído em 10/12
- `./mvnw test`: **109 testes verdes** (Postgres no ar). `ServicoRecebimentoTest` com 13 casos e
  `WebhookControllerTest` com 4.
- A5 resolvido com o enum `ASSINATURA_EXPIRADA`; `EnvioController` mapeia
  `ASSINATURA_INVALIDA|ASSINATURA_EXPIRADA` para 500 (impossível no envio interno, que gera o timestamp).
- A2: default `aceitarV1=true`/`janela=300` quando o yml não traz a seção (`WebhookProperties`).
- A7: `testar-webhooks.sh` migrou para v2 e ganhou os cenários "X-Evento trocado" e "timestamp fora da
  janela". A conferência end-to-end com a app no ar depende do Kafka (Fase B mexe nisso).
- Próximo: Fase B (confirmar a entrega ao Kafka antes do 202).

### Verificação
```bash
./mvnw test
./mvnw spring-boot:run            # outro terminal:
./scripts/testar-webhooks.sh      # todos os cenários OK
```

### Commit
`Assinatura HMAC cobre empresa/erp/evento e timestamp com janela anti-replay`

### Como explicar
"Habilitar de mensagem não é autenticar a mensagem inteira. O HMAC precisa cobrir tudo que decide o
efeito: parâmetro de roteamento (headers) e tempo (anti-replay). Versionei a fórmula para migrar sem
quebrar o ERP."

---

## Fase B — confirmar entrega ao Kafka antes do 202

### Problema
`ServicoRecebimento.publicar` ignora o future de `kafka.send`. Falha assíncrona (retries esgotados,
`delivery.timeout.ms`, liderança perdida) acontece depois do 202; o ERP acha que deu certo e não
reenvia. Detalhe: com broker totalmente fora o `send` pode falhar síncrono após `max.block.ms`
(60 s) e hoje virar 500.

### Passos
- [x] B1. `WebhookProperties`: `publicacao.timeoutMs` (ou constante documentada) e alinhar com
      `spring.kafka.producer.properties.delivery.timeout.ms` (o timeout do `get` deve ser menor que o
      de entrega, senão o produtor ainda está tentando quando respondemos 503).
- [x] B2. `ServicoRecebimento.publicar`: `kafka.send(...).get(timeout, MILLISECONDS)`:
      - sucesso → segue para `ACEITO`;
      - `TimeoutException` / `ExecutionException` → `Resultado.INDISPONIVEL` + log da causa;
      - `InterruptedException` → restaura o interrupt e devolve `INDISPONIVEL`.
- [x] B3. `WebhookController`: `INDISPONIVEL` → `503 Service Unavailable`.
- [x] B4. Testes (`ServicoRecebimentoTest`): future falho → `INDISPONIVEL`; future que não completa
      (timeout curto) → `INDISPONIVEL`; future completado → `ACEITO`.
- [x] B5. Smoke manual: derrubar o Kafka (`docker compose stop kafka`), POST com timeout curto → 503;
      subir e POST → 202.

### Concluído em 10/12
- `./mvnw test`: **112 testes verdes**.
- B1: `webhook.publicacao.timeout-ms` (padrão 5000) e `spring.kafka.producer.properties.max.block.ms`
  também 5 s — sem isso o `send()` fica até 60 s bloqueado no metadata quando o broker está fora.
  `delivery.timeout.ms` segue o default (120 s): se o `get` estourar e o envio completar depois, o
  reenvio do ERP duplica e a idempotência do consumidor absorve (unique partição/offset + hash_body).
- B5 ao vivo: Kafka no ar → 202 em ~0,1 s; Kafka parado → **503 em ~5 s**; Kafka de volta → 202.
- `EnvioController` (console) mapeia `INDISPONIVEL` para 503 também.

### Notas
- O produtor já vem com `acks=all` + idempotência: future completado = mensagem durável no broker.
- Se o timeout estourar e o envio completar depois, o ERP reenvia e duplica: quem absorve é a
  idempotência do consumidor (`UNIQUE (kafka_particao, kafka_offset)` + `hash_body`).
- Não há escrita no banco antes do 202, então esperar o ack resolve o lado do produtor (outbox só
  seria necessário se houvesse dual write).

### Verificação
```bash
./mvnw test
docker compose stop kafka && curl -i -X POST ... ; docker compose start kafka
```

### Commit
`Confirma entrega ao Kafka antes do 202 e responde 503 quando falha`

### Como explicar
"202 significa 'aceitei para processar'. Se eu não confirmei a persistência no broker, não posso
prometer isso. Espero o ack com timeout e devolvo 503 para o cliente reenviar; a idempotência do
consumidor torna o reenvio seguro."

---

## Fase C — DevSecOps no pipeline

### Problema
`Jenkinsfile` não tem nenhuma etapa de segurança. O primeiro passo é barato e cobre três classes:
dependência vulnerável (Trivy), código inseguro (Semgrep) e segredo vazado (gitleaks).

### Passos
- [x] C1. **Segredos** no stage `Testes` (ou stage paralelo): `gitleaks detect --no-git` no workspace
      (a convenção do projeto já proíbe segredo real; isto é rede de proteção).
- [x] C2. **SAST**: `semgrep --config p/java --config p/typescript` (ou `p/default`) sobre o fonte.
- [x] C3. **Imagem/dependências**: depois de `Imagem Docker`,
      `trivy image --exit-code 1 --severity HIGH,CRITICAL webhook-receiver:<tag>`.
- [x] C4. Rodar como `docker run --rm --volumes-from jenkins ...` (mesmo padrão do stage Front, já que o
      agente não tem as ferramentas). Sempre antes do deploy.
- [x] C5. Começar em modo relatório (não bloquear) por 1–2 execuções para calibrar falso positivo;
      depois ligar `--exit-code` para HIGH/CRITICAL.

### Concluído em 10/12
- Stages novos no `Jenkinsfile`: `Segredos` (gitleaks), `SAST` (Semgrep) e `Imagem segura` (Trivy),
  este último depois do build da imagem e antes do deploy.
- Parâmetro `SEGURANCA_BLOQUEIA` (default `false`): achado (exit 1) vira relatório; erro da ferramenta
  (exit 2+) sempre falha. Ligar quando a baseline estiver limpa.
- `.gitleaks.toml` com allowlist comentada dos falsos positivos (exemplos de curl em docs e a senha
  padrão de dev do seed).
- Comandos validados fora do Jenkins: gitleaks 0 vazamentos no checkout limpo; Semgrep 0 achados em
  147 arquivos (p/java + p/typescript); Trivy na imagem local achou 3 HIGH no jar (lz4-java,
  snappy-java) + 1 no SO (libc) — por isso o bloqueio começa desligado.
- Semgrep em Docker exige `SEMGREP_SRC_DIRECTORY`: a imagem assume o código em `/src`, e o workspace
  do Jenkins fica em `/workspace`.

### Verificação
Rodar o pipeline com `DEPLOY` desmarcado e conferir os relatórios; depois marcar para garantir que o
deploy só acontece com os scans verdes.

### Commit
`Pipeline: Trivy na imagem, Semgrep no fonte e gitleaks para segredos`

### Como explicar
"Shift-left: falhar em 5 minutos no CI é mais barato que descobrir em produção. Trivy olha
dependência/imagem, Semgrep o código, gitleaks o que não deveria ter sido commitado. Bloquear só
HIGH/CRITICAL para o pipeline continuar útil."

---

## Checklist final
- [ ] `./mvnw test` verde (101+ testes).
- [ ] `./scripts/testar-webhooks.sh` verde com a app no ar.
- [ ] Pipeline completo verde com os três scans.
- [ ] Atualizar `docs/HANDOFF.md` (estado + decisões) ao concluir cada fase.
