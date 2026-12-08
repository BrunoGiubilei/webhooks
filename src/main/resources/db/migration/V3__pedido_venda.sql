-- V3: pedido de venda (o evento VENDAS cria pedido + itens e baixa o estoque).
-- O numero do pedido e unico por empresa: chave de idempotencia de negocio.
-- item_pedido aponta para a linha do ledger que explica a baixa.

CREATE TABLE pedido (
    id BIGSERIAL PRIMARY KEY,
    empresa_id BIGINT NOT NULL REFERENCES empresa(id),
    numero TEXT NOT NULL,
    cliente TEXT,
    status TEXT NOT NULL DEFAULT 'CONFIRMADO' CHECK (status IN ('CONFIRMADO', 'CANCELADO')),
    webhook_id BIGINT NOT NULL REFERENCES webhook(id),
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_pedido_empresa_numero UNIQUE (empresa_id, numero)
);

CREATE TABLE item_pedido (
    id BIGSERIAL PRIMARY KEY,
    pedido_id BIGINT NOT NULL REFERENCES pedido(id) ON DELETE CASCADE,
    produto_id BIGINT NOT NULL REFERENCES produto(id),
    deposito_id BIGINT NOT NULL REFERENCES deposito(id),
    quantidade NUMERIC(14,3) NOT NULL CHECK (quantidade > 0),
    saldo_anterior NUMERIC(14,3) NOT NULL,
    saldo_novo NUMERIC(14,3) NOT NULL,
    movimentacao_id BIGINT NOT NULL REFERENCES movimentacao_estoque(id),
    CONSTRAINT uq_item_pedido_produto_deposito UNIQUE (pedido_id, produto_id, deposito_id)
);

CREATE INDEX ix_item_pedido_pedido ON item_pedido (pedido_id);
