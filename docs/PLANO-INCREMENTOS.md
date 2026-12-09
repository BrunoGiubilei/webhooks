# Plano: incrementos a partir do perfil Python/Django

> Criado em 09/12/2026 a partir de uma lista de requisitos de vaga (Python/Django, DRF,
> OAuth2, MySQL, pytest/VCR, Docker/K8s, GitLab CI, integracoes de terceiros, OWASP,
> diferenciais de observabilidade/SonarQube/GCP/React). O objetivo nao e virar a vaga:
> e extrair o que da para praticar neste projeto de estudo sem descaracteriza-lo.

## O que a lista pede x o que ja existe aqui

| Requisito da lista | Aqui hoje | Incremento escolhido |
|---|---|---|
| Docker + Kubernetes | k3d, HPA, probes, rolling update | ja coberto |
| CI/CD + Git | Jenkins + Bitbucket YAML + commits pequenos | `.gitlab-ci.yml` equivalente |
| Observabilidade | Micrometer/Prometheus, lag no broker, gauge x counter | logs estruturados (ideia futura) |
| GCP | mapeado (Pub/Sub, Dataflow, Spanner) | ja estudado |
| React / Node | SPA React; Node como tooling | ja coberto |
| OWASP + segredos | env vars, sem credencial no codigo | **gitleaks** + OWASP dependency-check |
| Testes com pytest (fixtures, mocks, VCR) | JUnit/Mockito; Python sem testes | **pytest** nos scripts + **WireMock** (record/replay) |
| Integracao com APIs de terceiros | nao existe | **cliente HTTP externo** com timeout/retry/circuit breaker |
| OAuth2 | usa HTTP Basic | **Keycloak/OIDC** |
| MySQL | Postgres | **laboratorio comparativo** |
| Django/DRF, Python 3 | nao se aplica a este repo | fora do escopo (seria outro projeto) |
| Sistemas legados / SonarQube | parcial | SonarQube local (pesado) fica como opcional |
| Agile / equipe | nao se pratica sozinho | fica para a entrevista |

## Ordem das fases (custo crescente)

Cada fase termina com teste/verificacao e commit pequeno.

### Fase 0 - limpar a arvore

`git status` tem mudancas nao commitadas (docs, `plataforma-web`, `scripts/plataforma.sh`).
Commitar antes de comecar, senao cada incremento se mistura com trabalho em andamento.

### Fase 1 - gitleaks + OWASP no pipeline

- `.gitleaks.toml` com allowlist dos segredos de estudo (`troque-isto`, fixtures de teste).
- `gitleaks detect` no historico inteiro; achado real vira rotacao ou allowlist justificada.
- Pre-commit hook + stage `Seguranca` no `Jenkinsfile`: gitleaks e
  `./mvnw org.owasp:dependency-check-maven:check` (primeira execucao baixa o NVD; API key via env).
- Validar: pipeline verde e um segredo falso num branch realmente pego.
- *Como explicar:* segredo vazado no historico nao adianta remover no commit seguinte; o scan roda
  no CI e no pre-commit porque barato agora e melhor que rotacao depois.

### Fase 2 - pytest nos scripts Python

- `scripts/tests/` com `pytest`, fixtures (`tmp_path`, `monkeypatch`) e `vcrpy`/`responses` para mockar HTTP.
- Extrair funcoes puras de `simular-carga.py` (geracao de payload, montagem do cenario) para modulo testavel.
- `pytest` no `scripts/requirements.txt`; rodar `pytest -q`.
- *Como explicar:* fixture monta o estado, mock isola a borda, VCR grava a resposta HTTP uma vez e
  reexecuta offline.

### Fase 3 - GitLab CI equivalente

- `.gitlab-ci.yml` com stages `test` (Maven + Vitest), `security` (gitleaks), `package`, `image` e
  `deploy` manual, cache de `~/.m2` e `node_modules`, artifacts do surefire.
- Sem GitLab local: validar o YAML (`yamllint`, `gitlab-ci-local` se quiser executar) e documentar a
  correspondencia com o `Jenkinsfile`.
- Versionamento semantico: `scripts/versao.sh` derivando versao de tags (`git describe`), usada nas tags de imagem.
- *Como explicar:* pipeline e codigo; o mesmo desenho portado de Jenkins para Bitbucket e GitLab mostra
  que o conceito independe da ferramenta.

### Fase 4 - cliente de API externa + WireMock

- `NotificadorExterno` chamando um endpoint de "mensageria" mockado; config em `WebhookProperties`
  (`webhook.notificacao.url`, timeout).
- Chamada **depois do commit** via `@TransactionalEventListener(AFTER_COMMIT)`: nunca segurar conexao do
  banco esperando terceiro.
- Resilience4j: timeout, retry e circuit breaker.
- Testes com WireMock: 200, 500 com retry, timeout e circuito aberto; container WireMock opcional para demo.
- Validar: `./mvnw test` + cenario no `cenarios.sh`.
- *Como explicar:* VCR no mundo Java e WireMock (grava/reexecuta a conversa HTTP); integracao externa
  fora da transacao evita pool esgotado por lentidao de terceiro.

### Fase 5 - laboratorio MySQL comparativo

- Perfil `mysql` no compose (porta 3307, `mem_limit`), schema reduzido equivalente.
- `scripts/estudo-sql-mysql/` + secao no `ESTUDOS.md`: `EXPLAIN`, indice parcial (MySQL nao tem ->
  alternativa), `ON DUPLICATE KEY UPDATE` x `ON CONFLICT`, `SELECT ... FOR UPDATE` (gap lock),
  `REPEATABLE READ` x `READ COMMITTED`, `utf8mb4`, `AUTO_INCREMENT` x `BIGSERIAL`, `JSON` x `JSONB`.
- *Como explicar:* mesmo modelo relacional, dialeto e engine diferentes: indice parcial vira gambiarra
  no MySQL, gap lock aparece no REPEATABLE READ e upsert tem sintaxe propria.

### Fase 6 - OAuth2/OIDC com Keycloak (ultima, a maior)

- Keycloak no compose (limite de memoria; parar o k3d enquanto roda), realm `webhooks` importado por
  JSON: cliente publico `plataforma-web` (Authorization Code + **PKCE**), roles `ADMIN`/`OPERADOR`,
  usuarios de teste.
- Spring vira **resource server** (`oauth2-resource-server`, JWT): `SecurityFilterChain`, roles do token
  -> authorities; Basic mantido so no perfil `local` para os scripts.
- SPA: `oidc-client-ts` (ou `keycloak-js`) com login por redirect, refresh de token e remocao do
  formulario usuario/senha.
- Decisao a discutir na hora: a tabela `usuario` e aposentada ou fica so como auditoria?
- Testes: `@WebMvcTest` com `jwt()` do spring-security-test; e2e do Playwright com login no Keycloak.
- Validar: SPA loga, `curl` sem token da 401, token de OPERADOR da 403 no que e ADMIN.
- *Como explicar:* Authorization Code + PKCE troca cookie de sessao por JWT curto: a SPA nunca ve senha,
  a API so valida assinatura, e Basic restrito ao perfil local mostra a diferenca entre autenticacao de
  estudo e federada.

## Riscos e limites honestos

- **Maquina do Bruno: Linux Mint, 12 GB de RAM, disco com ~24% livre.** Kafka + Postgres + MySQL +
  Keycloak + k3d ao mesmo tempo nao coexistem com folga: usar perfis do compose e desligar o que nao
  esta em uso. Disco a 24% pede `docker system df` antes das fases 1 e 5 (imagens, NVD do
  dependency-check e volumes crescem rapido).
- **OWASP dependency-check** e lento no primeiro run e sem API key do NVD pode ser mais ainda.
- **Keycloak** e a fase com mais chance de quebrar (redirect URI, CORS, clock skew, roles no token),
  por isso vem por ultimo, quando o resto esta estavel.
