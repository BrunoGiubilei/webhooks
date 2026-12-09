# PLANO — nova plataforma web (substituir o Streamlit)

Status: fases 0–7 concluídas em 08/12. O plano foi cumprido; o Streamlit antigo foi aposentado.
Última atualização: 08/12/2026.

## Onde estamos

- **API Spring Boot** (Java 21): recepção de webhooks, HMAC, Kafka, consumidor idempotente,
  Postgres/Flyway, segurança Basic com perfis, regras de estoque/vendas/clientes e a API do
  console (`/api/eventos`, `/api/dlt`, `/api/simulacao`, `/api/webhooks`, `/api/cadastros`...).
- **Console Streamlit** (`scripts/plataforma/`): cliente HTTP da API. Funciona bem como
  laboratório, mas tem limites: layout engessado, cada interação reexecuta o script inteiro,
  estado em `session_state`, controle fino de UI quase nulo, testes de tela fracos e um processo
  Python separado no deploy.

## A decisão que importa: o backend não muda

O Streamlit é só **um cliente** da API. Trocar o console não exige mexer em Kafka, banco,
segurança ou regra de negócio. Reescrever o backend junto seria escopo novo (e caro) sem
benefício: a API já concentra a regra, a validação de borda e a autenticação.

Antes de trocar o cliente, padronizar o contrato:

1. **Erros padronizados** (feito em 08/12): toda resposta de erro é `ErroApi {status, mensagem}`.
2. **OpenAPI**: `springdoc-openapi` publica `/v3/api-docs`; o front gera tipos TypeScript
   (`openapi-typescript`) e nunca adivinha o nome de um campo.
3. **Mesma origem**: servir a SPA pelo próprio Spring Boot (`static/`) evita CORS e permite
   cookie de sessão. Se o front for service separado (nginx), aí tem CORS e base URL explícita.
4. **Autenticação**: hoje HTTP Basic (o Streamlit manda usuário/senha em cada chamada). Para
   navegador, a evolução natural é sessão com cookie `HttpOnly` (form login) ou JWT; Basic
   continua aceitável no estudo local.

## Opções de front-end (comparadas)

| Stack | Prós | Contras | Mercado / transferência |
|---|---|---|---|
| **React + TypeScript + Vite** (recomendada) | Maior ecossistema, componentes e bibliotecas para tudo, build estático, mercado gigante | Precisa aprender TS/JS, hooks, bundler | Alta: vaga de front/plataforma pede React |
| **Vue 3 + TypeScript + Vite** | Curva mais suave que React, docs ótimas, ótimo para CRUD | Ecossistema menor que React | Boa no Brasil (empresas usam bastante) |
| **Angular** | Padrão de empresa grande, TypeScript “de fábrica”, tudo incluso | Verboso, curva alta, overkill para um console | Alto em corporativo (bancos, ERPs) |
| **Svelte 5 / SvelteKit** | Código enxuto, sem virtual DOM | Ecossistema e vagas menores | Média |
| **HTMX + Thymeleaf** | Fica 100% em Java (o backend já é Spring MVC), sem build de front, rápido de fazer | Pouco JS de verdade, mercado menor, UI mais simples | Baixa/média; ótimo se o objetivo for produtividade |
| **Next.js** | SSR/SEO, full-stack TS | Precisa de servidor Node, complexidade que um console interno não usa | Alta, mas para sites públicos |

**Recomendação: React 19 + TypeScript + Vite**, mantendo a API Spring Boot como está.

Por quê:

- TypeScript tipado combinado com OpenAPI pega erro de contrato em tempo de compilação (o mesmo
  papel do `@Valid` na borda, agora no cliente).
- Vite gera arquivos estáticos: nada de servidor Node em produção; o build vira `dist/` servido
  pelo Spring Boot ou por um nginx.
- React é o que mais aparece em vaga e o ecossistema tem resposta pronta para tabela, gráfico,
  formulário e cache de API.
- Se a prioridade for “sair do Streamlit rápido sem aprender front”, a resposta honesta é
  **HTMX + Thymeleaf** (ou Vaadin), não React. Menos mercado, mais velocidade.

## Stack recomendada em detalhe

| Papel | Escolha | Por quê |
|---|---|---|
| Base | React 19 + TypeScript + Vite | SPA estática, tipagem, hot reload |
| Rotas | React Router | URLs por página (eventos, dlt, cadastros...) |
| Dados da API | TanStack Query | cache, refetch, estado de loading/erro por query |
| HTTP | `fetch` (ou `ky`/`axios`) | um wrapper com base URL + Basic/sessão |
| UI | Tailwind CSS + shadcn/ui | componentes acessíveis sem inventar design system |
| Formulários | React Hook Form + Zod | validação no cliente espelhando a borda |
| Tabelas | TanStack Table | filtros, paginação, ordenação |
| Gráficos | Recharts (ou ECharts) | painel de métricas/lag/status |
| Testes | Vitest + Testing Library + Playwright | unidade, componente e fluxo de tela |
| Contrato | springdoc-openapi + openapi-typescript | tipos do front nascem da API |

## Arquitetura alvo

```
navegador
   │  HTTPS (prod) / http://localhost:8080 (estudo)
   ▼
Spring Boot ──── /api/**  (regra, auth, validação, ErroApi)
   │               └── estático: SPA (index.html, assets)  ← mesma origem, sem CORS
   ├── Kafka (eventos)     ├── Postgres (estado/auditoria)
   └── /actuator/prometheus (métricas)
```

- **Fase de estudo:** SPA buildada dentro do jar (`src/main/resources/static`) = um único
  artefato, um deploy, um port-forward no k3d.
- **Produção de verdade:** nginx/CDN na frente para a SPA + API atrás; aí entra CORS e cookie
  com `SameSite`/`Secure`.

## Roadmap em fases

### Fase 0 — contrato pronto (agora)
- [x] `ErroApi` padronizado em toda a API (TratadorErros com catch-all).
- [x] `springdoc-openapi` 3.2.1 + `/v3/api-docs` acessível no perfil local (28 paths, Swagger UI em `/swagger-ui.html`).
- [x] Decidido (08/12): SPA servida pelo Spring Boot (`src/main/resources/static`) no estudo; nginx só em produção.
- [x] Decidido (08/12): HTTP Basic nas fases 1–3; sessão/JWT na fase 4.

**Pronto quando:** o `/v3/api-docs` responde e o console atual continua funcionando.

### Fase 1 — esqueleto + login + layout (feita em 08/12)
- `npm create vite@latest plataforma-web -- --template react-ts`.
- Layout com menu lateral (uma rota por página do Streamlit), tema claro/escuro.
- `api.ts`: base URL, credenciais, tratamento de `ErroApi` (mostrar `mensagem`, não o JSON cru).
- Tela de login (Basic) guardando usuário/senha só na sessão do navegador.

**Estudar:** TypeScript básico, componente/props/estado, `fetch`, `useEffect` x TanStack Query.
**Pronto quando:** loga, lê `/api/sessao` e navega entre páginas vazias.

### Fase 2 — páginas de leitura (feita em 08/12)
- Eventos: lista com filtros (status, empresa, ERP, evento, texto), paginação, detalhe.
- DLT: lista de mensagens e botão de reprocessar (ADMIN).
- Simulação: estado atual (métricas enviados/aceitos/erros).
- Estoque e Integrações: consulta.

**Estudar:** TanStack Query (cache/refetch), tabela, formulário de filtro, estados de erro.
**Pronto quando:** todas as telas de leitura do Streamlit têm equivalente e o streamlit pode ser
desligado sem perder consulta.

### Fase 3 — páginas de escrita (feita em 08/12)
- Gerar eventos (um webhook, cenário multi-evento e simulação de carga).
- Cadastros (empresa/ERP/evento/depósito), Produtos, Clientes finais, Usuários, Integrações.
- Feedback de sucesso/erro por `ErroApi`; confirmação em operação destrutiva.

**Estudar:** mutações no TanStack Query, React Hook Form + Zod, invalidação de cache.
**Pronto quando:** o fluxo do Streamlit inteiro existe na SPA.

### Fase 4 — painel de métricas (feita em 08/12)
- Consumir `/actuator/prometheus` (via proxy da API, para não abrir o actuator) ou o Prometheus.
- Gráficos: taxa do counter `webhook.eventos`, lag broker por partição, status por 5 s, DLT.
- Auto-refresh com intervalo (equivalente ao `@st.fragment(run_every=...)`).

**Estudar:** parsing de OpenMetrics, Recharts, polling x WebSocket.
**Pronto quando:** o painel mostra as mesmas séries do `painel.py`.

### Fase 5 — testes e CI (feita em 08/12)
- Vitest + Testing Library para componentes/hooks; Playwright para login, enviar evento,
  filtrar, reprocessar DLT.
- Jenkins: stage `npm ci && npm run test && npm run build` antes do `./mvnw package`.

**Estudar:** testes de front, mock de API (MSW), Playwright.
**Pronto quando:** o pipeline falha se o front quebrar.

### Fase 6 — empacotamento e deploy (feita em 08/12)
- Copiar `dist/` para `src/main/resources/static` no `process-resources` do Maven (ou estágio
  separado no Jenkins) e seguir o deploy atual no k3d.
- Opcional: Dockerfile do front com nginx.

**Pronto quando:** `port-forward` abre a SPA e todos os fluxos usam a API do cluster.

### Fase 7 — aposentar o Streamlit (feita em 08/12)
- Console antigo (`scripts/plataforma/`) removido depois que as 11 rotas ganharam e2e na SPA (15 testes Playwright).
- Streamlit continua no laboratório: `painel.py` e `simular-carga.py`; dependências movidas para `scripts/requirements.txt`.

## Decisões tomadas (08/12)

1. **Front:** React 19 + TypeScript + Vite.
2. **Origem:** SPA dentro do Spring Boot (`static/`) no estudo; nginx só em produção.
3. **Auth:** HTTP Basic nas fases 1–3; sessão/JWT na fase 4.
4. **Gráficos:** Recharts para começar; ECharts se precisar de séries grandes (a decidir na fase 4).

## Como explicar isso em voz alta

"O Streamlit é ótimo para laboratório, mas é um processo Python separado, reexecuta o script a
cada clique e não controla a UI de verdade. A regra de negócio já está na API Spring Boot, então
troquei só o cliente: uma SPA React+TypeScript buildada como estático, servida pela mesma origem,
consumindo o contrato OpenAPI. Isso me dá tipagem de contrato, testes de tela e um deploy só.
Se o objetivo fosse velocidade e ficar 100% em Java, HTMX+Thymeleaf seria a alternativa honesta."
