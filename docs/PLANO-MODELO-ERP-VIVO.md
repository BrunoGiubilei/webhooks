# Plano: modelo ERP vivo (estoque, usuários e catálogos)

> Criado em 08/12/2026 a partir das decisões do Bruno. Estado de partida: projeto `~/estudo/webhooks`
> (receptor Spring Boot + Kafka + Postgres, console Streamlit sobre API Spring, app rodando no k3d).

## 1. Objetivo

Sair do "playground de testes" e virar um sistema funcional, no espírito de um ERP:

- eventos que causam **efeito de domínio** (movimentar estoque de verdade), não só `status = 3`;
- cadastros reais: empresa, ERP, evento, usuário, depósito, produto;
- histórico auditável de cada mudança de saldo;
- console de operação para tudo isso;
- corrigir o 401 do envio de webhook (o segredo do cliente não pode ser conhecido pelo console).

## 2. Estado atual (o que existe hoje)

Banco (só duas tabelas):

- `webhook` - inbox/auditoria: empresa, erp, evento, hash_body, request/response crus, status 1-5,
  tentativas, kafka_particao/offset.
- `cliente` - integração empresa/ERP: segredo HMAC, ativo, `UNIQUE(empresa, erp)`.

Usuários do console em `application.yml` (`console.usuarios`, memória). Não existe produto, estoque,
movimentação nem catálogo de eventos.

Cliente cadastrado no ambiente: `empresa-exemplo / erp-exemplo` (ativo, segredo próprio).

### Por que deu 401

`SegredoService.buscar()` dá precedência ao segredo do cliente cadastrado. O console assina o body com
`WEBHOOK_SEGREDO` (global). Ao escolher `empresa-exemplo/erp-exemplo` no seletor novo, a assinatura passou a
ser comparada com o segredo da integração -> 401. O segredo do cliente é mascarado na API de propósito: o
console não tem como assinar por conta própria.

## 3. Decisões tomadas (respostas do Bruno)

1. Migração de schema: **Flyway**.
2. Produto desconhecido em evento de estoque: **usar o recomendado** -> falhar com erro claro
   (status 4 + DLT) e ter tela de cadastro de produtos.
3. Estoque: **por produto + depósito**.
4. Saldo negativo: **permitir só se a empresa estiver configurada assim** -> flag
   `empresa.permitir_estoque_negativo`.
5. Usuários: **migrar para o banco com BCrypt**.
6. Evento: **travar no catálogo** `evento` + tela administrativa para criar novos.
7. **Kafka headers** para empresa/ERP/evento (dívida anotada no HANDOFF): entra no plano.

## 4. Conceitos que aparecem neste plano

**Flyway** é controle de versão do schema do banco. Cada alteração vira um arquivo SQL imutável com
versão (`V1__schema_inicial.sql`, `V2__modelo_erp.sql`...). O Flyway mantém a tabela
`flyway_schema_history` com o que já foi aplicado (versão + checksum) e, ao subir a aplicação, executa
só o que falta, em ordem, dentro de transação. Regras de ouro: nunca editar uma migração já aplicada
(o checksum muda e ele recusa); correção é uma migração nova. Em banco que já tem schema, usa-se
`baseline-on-migrate` para marcar o ponto de partida sem reexecutar o passado.

**BCrypt** é um algoritmo de hash de senha com salt embutido e custo ajustável. `encode("admin123")`
devolve algo como `$2a$10$...`; `matches("admin123", hash)` recalcula com o mesmo salt/custo e compara.
É mão única: do hash não se volta à senha, e a mesma senha gera hashes diferentes. O custo (10 por
padrão = 2^10 rodadas) deixa o ataque de força bruta caro. O Spring Security já usa `BCryptPasswordEncoder`
neste projeto para os usuários em memória; o que muda é guardar o hash no banco e carregar o usuário dele.

Contraste importante: **senha = hash (irreversível)**; **segredo HMAC = reversível** (a aplicação precisa
do valor original para calcular a assinatura), então segredo HMAC vai para cofre/KMS, nunca para hash.

**Saldo materializado x ledger**: `estoque.quantidade` é o saldo atual, rápido de ler e atualizado sob
lock. `movimentacao_estoque` é o histórico imutável (cada linha explica como o saldo mudou). O ledger é
a fonte auditável; o saldo é um cache consistente mantido na mesma transação. Um job de reconciliação
pode comparar os dois (`SUM(movimentações)` x saldo).

**Lock pessimista x ordem por chave**: a ordem do Kafka garante sequência por chave
(`empresa_erp_evento`), mas dois eventos do mesmo produto podem vir de chaves diferentes (partições
diferentes). O saldo é protegido por `SELECT ... FOR UPDATE` na linha de `estoque`, não pela ordem.

## 5. Modelo de dados alvo

Tudo em migrações Flyway (`src/main/resources/db/migration/`).

- `V1__schema_inicial.sql` = DDL atual de `webhook` e `cliente` (documenta o passado; em banco existente
  é pulada pelo baseline).
- `V2__modelo_erp.sql` = o modelo abaixo + backfill + seeds.
- Regras novas depois = `V3__...`, `V4__...`.

```sql
CREATE TABLE empresa (
    id BIGSERIAL PRIMARY KEY,
    nome TEXT NOT NULL UNIQUE,
    cnpj TEXT UNIQUE,
    permitir_estoque_negativo BOOLEAN NOT NULL DEFAULT false,
    ativo BOOLEAN NOT NULL DEFAULT true,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE erp (
    id BIGSERIAL PRIMARY KEY,
    codigo TEXT NOT NULL UNIQUE,
    nome TEXT NOT NULL,
    ativo BOOLEAN NOT NULL DEFAULT true,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE evento (
    id BIGSERIAL PRIMARY KEY,
    codigo TEXT NOT NULL UNIQUE,
    nome TEXT NOT NULL,
    descricao TEXT,
    ativo BOOLEAN NOT NULL DEFAULT true,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- cliente passa a referenciar empresa/erp em vez de guardar texto solto
ALTER TABLE cliente ADD COLUMN empresa_id BIGINT REFERENCES empresa(id);
ALTER TABLE cliente ADD COLUMN erp_id BIGINT REFERENCES erp(id);
-- (backfill a partir dos textos antigos, depois NOT NULL, drop das colunas texto
--  e UNIQUE(empresa_id, erp_id) no lugar de UNIQUE(empresa, erp))

CREATE TABLE perfil (
    id SMALLSERIAL PRIMARY KEY,
    nome TEXT NOT NULL UNIQUE            -- ADMIN, OPERADOR
);

CREATE TABLE usuario (
    id BIGSERIAL PRIMARY KEY,
    nome TEXT NOT NULL UNIQUE,
    senha_hash TEXT NOT NULL,            -- BCrypt, nunca senha em texto
    ativo BOOLEAN NOT NULL DEFAULT true,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE usuario_perfil (
    usuario_id BIGINT NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    perfil_id SMALLINT NOT NULL REFERENCES perfil(id),
    PRIMARY KEY (usuario_id, perfil_id)
);

CREATE TABLE deposito (
    id BIGSERIAL PRIMARY KEY,
    empresa_id BIGINT NOT NULL REFERENCES empresa(id),
    codigo TEXT NOT NULL,               -- ex.: "01"
    nome TEXT NOT NULL,                 -- ex.: "Principal"
    ativo BOOLEAN NOT NULL DEFAULT true,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_deposito_empresa_codigo UNIQUE (empresa_id, codigo)
);

CREATE TABLE produto (
    id BIGSERIAL PRIMARY KEY,
    empresa_id BIGINT NOT NULL REFERENCES empresa(id),
    sku TEXT NOT NULL,
    codbarras TEXT,
    nome TEXT NOT NULL,
    unidade TEXT NOT NULL DEFAULT 'UN',
    ativo BOOLEAN NOT NULL DEFAULT true,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_produto_sku UNIQUE (empresa_id, sku)
);
CREATE UNIQUE INDEX uq_produto_codbarras
    ON produto (empresa_id, codbarras) WHERE codbarras IS NOT NULL;

CREATE TABLE estoque (
    produto_id BIGINT NOT NULL REFERENCES produto(id),
    deposito_id BIGINT NOT NULL REFERENCES deposito(id),
    quantidade NUMERIC(14,3) NOT NULL DEFAULT 0,
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (produto_id, deposito_id)
);

CREATE TABLE movimentacao_estoque (
    id BIGSERIAL PRIMARY KEY,
    webhook_id BIGINT NOT NULL REFERENCES webhook(id),
    produto_id BIGINT NOT NULL REFERENCES produto(id),
    deposito_id BIGINT NOT NULL REFERENCES deposito(id),
    tipo TEXT NOT NULL CHECK (tipo IN ('ENTRADA', 'SAIDA', 'AJUSTE')),
    quantidade NUMERIC(14,3) NOT NULL CHECK (quantidade > 0),
    saldo_anterior NUMERIC(14,3) NOT NULL,
    saldo_novo NUMERIC(14,3) NOT NULL,
    motivo TEXT,
    documento TEXT,
    ocorrido_em TIMESTAMPTZ,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_mov_saldo CHECK (
        (tipo = 'ENTRADA' AND saldo_novo = saldo_anterior + quantidade) OR
        (tipo = 'SAIDA'   AND saldo_novo = saldo_anterior - quantidade) OR
        (tipo = 'AJUSTE'  AND quantidade = abs(saldo_novo - saldo_anterior))
    )
);
CREATE UNIQUE INDEX uq_mov_webhook_item
    ON movimentacao_estoque (webhook_id, produto_id, deposito_id);
CREATE INDEX ix_mov_produto_deposito
    ON movimentacao_estoque (produto_id, deposito_id, criado_em DESC);
```

Notas de modelagem (para defender):

- `webhook` continua inbox/auditoria com empresa/erp/evento em texto: ela registra o que chegou,
  inclusive evento inválido. FK ali rejeitaria o registro antes da auditoria.
- Não há `CHECK (quantidade >= 0)` em `estoque`: a regra depende de `empresa.permitir_estoque_negativo`
  (outra tabela), então é validada no handler, dentro da transação.
- `movimentacao_estoque.webhook_id NOT NULL`: todo movimento nasce de um evento. Ajuste manual no
  console, quando existir, vira `usuario_id` + `webhook_id` nulo numa migração futura (é para isso que
  Flyway serve).
- Consistência cruzada produto.empresa x depósito.empresa é validada na aplicação; FKs compostas
  (`(empresa_id, id)`) são um exercício avançado, não a primeira versão.
- Backfill de `empresa`/`erp` a partir dos valores distintos de `cliente` **e** de `webhook` (para não
  perder o histórico de empresas de teste já vistas).

Seeds da V2: perfis `ADMIN`/`OPERADOR`; eventos `ESTOQUE`, `VENDAS`, `NOTA_FISCAL`, `PRODUTOS`; um
depósito `01 - Principal` para cada empresa existente.

## 6. Contrato do evento ESTOQUE

Headers (ver fase 4): `empresa`, `erp`, `evento`. Body:

```json
{
  "sku": "QM-500",
  "codbarras": "7891234567890",
  "deposito": "01",
  "tipo": "ENTRADA",
  "quantidade": 12,
  "motivo": "COMPRA",
  "documento": "NF-1234",
  "ocorridoEm": "2026-12-08T12:00:00Z"
}
```

Regras de validação:

- `sku` ou `codbarras` obrigatório; se os dois vierem, precisam apontar para o mesmo produto.
- `deposito` obrigatório (código; o console lista os depósitos da empresa).
- `tipo`: `ENTRADA` | `SAIDA` | `AJUSTE`.
- `quantidade` (delta > 0) obrigatória para ENTRADA/SAIDA; `estoqueNovo` (absoluto >= 0) obrigatório
  para AJUSTE. Nunca os dois.
- `motivo`, `documento`, `ocorridoEm` opcionais.
- Produto/depósito inexistente = erro de negócio (status 4 + DLT), não cria cadastro escondido.

Processamento (tudo na mesma transação do `ProcessadorWebhook`):

1. Resolve empresa/ERP/evento (headers do Kafka; fallback para a chave).
2. Valida payload e resolve `produto` (empresa + sku/codbarras) e `deposito` (empresa + código).
3. `INSERT INTO estoque (produto_id, deposito_id) VALUES (?, ?) ON CONFLICT DO NOTHING`
   (primeiro movimento cria a linha).
4. `SELECT quantidade ... FOR UPDATE` (serializa concorrentes do mesmo produto/depósito).
5. Calcula `saldo_novo`; se negativo e a empresa não permite, lança erro (rollback -> retry -> DLT).
6. `INSERT` em `movimentacao_estoque`; `UPDATE estoque`.
7. `UPDATE webhook SET status = 3, response = <resumo JSON>`.

Idempotência: reentrega técnica é barrada pela unique `(kafka_particao, kafka_offset)`; duplicado de
negócio vira status 5 e não movimenta; a unique `(webhook_id, produto_id, deposito_id)` é a última
defesa contra movimento duplicado.

Eventos do catálogo sem handler de domínio: registra `response = "sem regra de dominio"`,
`status = 3` e loga aviso (não polui a DLT). Alternativa a discutir: tratar como erro.

## 7. Fases

### Fase 1 - Envio assinado pela API (corrige o 401)

- Extrair `ServicoRecebimento` (HMAC + publish no Kafka) de `WebhookController`.
- Criar `POST /api/webhooks` (autenticado): `{empresa, erp, evento, body}`; resolve o segredo com
  `SegredoService`, assina e usa o mesmo serviço de recebimento. O console nunca vê segredo.
- `comum.enviar_webhook` passa a chamar a API (some o `assinar`/`SEGREDO` do console).
- `SimulacaoServico` usa o mesmo serviço em vez de HTTP para si mesma (elimina o mesmo problema latente).
- Teste: enviar pela tela com `empresa-exemplo/erp-exemplo` retorna 202; `./mvnw test`; smoke test.
- Aceite: nenhum 401 ao gerar evento para cliente cadastrado.

### Fase 2 - Flyway + schema novo

- Dependências `flyway-core` e `flyway-database-postgresql`; config
  `spring.flyway.baseline-on-migrate=true` e `baseline-version=1`; plugin Maven opcional para
  `./mvnw flyway:info`.
- `V1` (schema atual), `V2` (modelo da seção 5 + backfill + seeds).
- Mover `db/init` para a V1 e remover o mount do `docker-compose.yml`.
- **Backup antes**: `docker compose exec -T postgres pg_dump -U webhooks webhooks > backup.sql`.
- Janela de indisponibilidade: a V2 remove colunas que o pod antigo lê -> parar a plataforma
  (`./scripts/plataforma.sh parar`), migrar/subir a versão nova e só então o console. Alternativa
  avançada: expand/contract em duas migrações (V2 adiciona, V3 remove depois do deploy).
- Aceite: `flyway_schema_history` com baseline 1 + V2; dados de `cliente` preservados;
  `./mvnw test` sobe contexto e aplica; app nova sobe.

### Fase 3 - Catálogos, administração e evento travado

- API: CRUD de `/api/cadastros/empresas`, `/erps`, `/eventos`, `/depositos` (leitura autenticada,
  escrita ADMIN). Clientes passa a usar selects de empresa/ERP (FK).
- Console: página "Cadastros" (ADMIN) com abas Empresas (flag de estoque negativo), ERPs, Eventos e
  Depósitos; "Gerar eventos" com Evento travado no catálogo (`accept_new_options=False`).
- Ao criar empresa, criar o depósito `01 - Principal` na mesma transação.
- Segredo do cliente: avaliar mostrar **uma vez** na criação/rotação (padrão de API key); listagens
  continuam mascaradas.
- Aceite: evento criado na tela admin aparece no seletor; inativado desaparece; smoke test OK.

### Fase 4 - Headers do Kafka

- Producer: `ProducerRecord` com headers `empresa`, `erp`, `evento` (chave continua
  `empresa_erp_evento` para a partição/ordem).
- Consumer: `ConsumerRecord`, lendo headers com fallback para `split("_", 3)` (backlog antigo não tem
  headers).
- `ProcessadorWebhook` e `RegistradorFalha` recebem os três valores (some o split duplicado).
- Aceite: empresa com `_` no nome processa certo; mensagens antigas do tópico continuam processando;
  `WebhookControllerTest` verifica os headers.

### Fase 5 - Estoque ponta a ponta

- Handler `ProcessadorEstoque` (interface `ProcessadorEvento` + `DespachanteEventos`; extensível para
  VENDAS etc.), validação do payload, lock, ledger, regra de estoque negativo, `response` com resumo.
- Exceção `PayloadInvalidoException` marcada como não-retentável no `DefaultErrorHandler` (vai direto
  para a DLT em vez de gastar 2 s de retry).
- Console: página Produtos (CRUD), página Estoque (saldo por empresa/depósito + histórico de
  movimentações), botão de body ESTOQUE no Gerar eventos.
- Testes (integração com Postgres): entrada/saída/ajuste; produto e depósito inexistentes; negativo
  bloqueado e permitido; reenvio não duplica; duas threads no mesmo produto = saldo correto.
- Aceite: evento ESTOQUE pelo console altera saldo e grava movimento; falha vai para DLT/status 4.

### Fase 6 - Usuários no banco (BCrypt)

- `UsuarioRepositorio`, `UsuarioDetalhesService implements UserDetailsService` (nome + perfis),
  seeder que cria admin/operador se a tabela estiver vazia (senhas de env, hash em runtime).
- Remover `console.usuarios` do yml e `ConsoleProperties` (se ficar sem uso).
- API `/api/usuarios` (ADMIN): listar, criar, ativar/desativar, resetar senha. Console: página
  Usuários.
- Aceite: login admin/operador funciona lendo do banco; hash no banco; usuário desativado não entra.

### Fase 7 - Próximos eventos de negócio

- `PRODUTOS`: cadastro/atualização de produto pelo evento.
- `VENDAS`: pedido + baixa de estoque (precisa `pedido`/`item_pedido`).
- `NOTA_FISCAL`: entrada de estoque.
- Um evento por vez, com contrato e teste.

## 8. Riscos e armadilhas

- Migração destrutiva: `pg_dump` antes; testar a V2 numa base copiada se possível.
- Pod antigo quebra quando a V2 roda: parar a plataforma ou fazer expand/contract.
- `db/init` e Flyway não podem ser duas fontes de verdade.
- Postgres com `max_connections=30`: app no cluster + teste local + `./mvnw test` pode estourar.
- Payload inválido não deve custar retry: classificar como não-retentável.
- Lock de estoque: se um evento futuro tiver vários itens, travar sempre na mesma ordem
  (produto_id, deposito_id) para evitar deadlock.
- Rebuild/redeploy no k3d depois de cada fase que mude a API (imagem por tag de commit).
- Manter `webhook` como inbox: não colocar regra de negócio nela.

## 9. Critério de pronto (visão final)

Um evento ESTOQUE enviado pelo console para `empresa-exemplo/erp-exemplo` atualiza o saldo do produto no
depósito, grava a movimentação com saldo anterior/novo, aparece no histórico do console, não duplica no
reenvio, respeita a flag de negativo da empresa e, se falhar, fica auditável em `webhook` (status 4),
na DLT e no reprocessamento.
