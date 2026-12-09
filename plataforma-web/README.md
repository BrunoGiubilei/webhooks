# Plataforma web (SPA)

Console em React 19 + TypeScript + Vite que consome a API Spring Boot do
projeto. Substituiu o console Streamlit (removido em 08/12; `scripts/painel.py` e
`scripts/simular-carga.py` continuam como laboratório).

## Rodar

```bash
npm install
npm run dev        # http://localhost:5173
```

A API precisa estar no ar em `http://localhost:8080` (`./mvnw spring-boot:run`):
o proxy do Vite manda `/api` e `/webhooks` para lá, então o código usa sempre
caminho relativo (mesma origem em dev e em produção).

## Testes

```bash
npm test           # Vitest + Testing Library (unidade e componente)
npm run test:e2e   # Playwright (exige a API no ar e npx playwright install chromium)
npm run build      # tsc -b + vite build
```

## Estrutura

- `src/api/` — contrato com a API: um módulo por domínio (`eventos`, `dlt`,
  `estoque`, `cadastros`, `produtos`, `clientes`, `usuarios`, `integracoes`,
  `simulacao`, `metricas`) sobre `cliente.ts` (Basic + `ErroApi`).
- `src/auth/` — credenciais na sessão do navegador e contexto de autenticação.
- `src/componentes/` — layout com menu e peças compartilhadas.
- `src/paginas/` — uma tela por página do console.
