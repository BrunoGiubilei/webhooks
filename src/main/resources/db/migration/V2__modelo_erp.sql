-- V2: modelo ERP vivo (cadastros, usuarios, deposito, produto, estoque e ledger).
-- Inclui o backfill dos textos antigos de cliente/webhook e os seeds minimos.
-- A tabela webhook continua inbox/auditoria com empresa/erp/evento em texto:
-- ela registra o que chegou, inclusive evento invalido, e uma FK rejeitaria o
-- registro antes da auditoria.

-- ---------------------------------------------------------------- cadastros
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

-- ------------------------------------------------- backfill dos textos soltos
-- cliente e a fonte oficial; webhook entra para nao perder empresas/ERPs de
-- teste que ja passaram pelo topico e ficariam sem cadastro.
INSERT INTO empresa (nome)
SELECT nome FROM (
    SELECT empresa AS nome FROM cliente
    UNION
    SELECT empresa FROM webhook
) vistos
ON CONFLICT (nome) DO NOTHING;

-- Sem nome conhecido, o proprio codigo serve de nome: a tela de cadastros
-- (fase 3) permite renomear.
INSERT INTO erp (codigo, nome)
SELECT codigo, codigo FROM (
    SELECT erp AS codigo FROM cliente
    UNION
    SELECT erp FROM webhook
) vistos
ON CONFLICT (codigo) DO NOTHING;

-- ------------------------------------------- cliente passa a referenciar FK
ALTER TABLE cliente ADD COLUMN empresa_id BIGINT REFERENCES empresa(id);
ALTER TABLE cliente ADD COLUMN erp_id BIGINT REFERENCES erp(id);

UPDATE cliente c SET empresa_id = e.id FROM empresa e WHERE e.nome = c.empresa;
UPDATE cliente c SET erp_id = r.id FROM erp r WHERE r.codigo = c.erp;

ALTER TABLE cliente ALTER COLUMN empresa_id SET NOT NULL;
ALTER TABLE cliente ALTER COLUMN erp_id SET NOT NULL;
ALTER TABLE cliente DROP CONSTRAINT uq_cliente_empresa_erp;
ALTER TABLE cliente DROP COLUMN empresa;
ALTER TABLE cliente DROP COLUMN erp;
ALTER TABLE cliente ADD CONSTRAINT uq_cliente_empresa_erp UNIQUE (empresa_id, erp_id);

-- ---------------------------------------------------------------- usuarios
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

-- -------------------------------------------------------- estoque e ledger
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

-- Saldo materializado: leitura rapida, atualizado sob lock na mesma transacao
-- do ledger. Nao ha CHECK (quantidade >= 0): a regra depende da flag da empresa
-- (outra tabela) e e validada no handler.
CREATE TABLE estoque (
    produto_id BIGINT NOT NULL REFERENCES produto(id),
    deposito_id BIGINT NOT NULL REFERENCES deposito(id),
    quantidade NUMERIC(14,3) NOT NULL DEFAULT 0,
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (produto_id, deposito_id)
);

-- Ledger imutavel: cada linha explica como o saldo mudou (auditoria).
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
-- Ultima defesa contra movimento duplicado do mesmo evento.
CREATE UNIQUE INDEX uq_mov_webhook_item
    ON movimentacao_estoque (webhook_id, produto_id, deposito_id);
CREATE INDEX ix_mov_produto_deposito
    ON movimentacao_estoque (produto_id, deposito_id, criado_em DESC);

-- ------------------------------------------------------------------ seeds
INSERT INTO perfil (nome) VALUES ('ADMIN'), ('OPERADOR');

INSERT INTO evento (codigo, nome, descricao) VALUES
    ('ESTOQUE', 'Estoque', 'Entrada, saida ou ajuste de saldo'),
    ('VENDAS', 'Vendas', 'Pedido de venda'),
    ('NOTA_FISCAL', 'Nota fiscal', 'Documento fiscal'),
    ('PRODUTOS', 'Produtos', 'Cadastro/atualizacao de produto');

-- Toda empresa existente ganha o deposito principal (a fase 3 cria junto com
-- cada empresa nova, na mesma transacao).
INSERT INTO deposito (empresa_id, codigo, nome)
SELECT id, '01', 'Principal' FROM empresa;
