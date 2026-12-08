-- V5: cliente final do pedido + cadastro sincronizado pelo documento.
--
-- Antes: pedido.cliente era so um texto livre vindo do ERP, sem relacao com
-- nenhum cadastro. Agora o texto continua sendo o snapshot do que chegou, e
-- cliente_id aponta para o cadastro por empresa. O evento VENDAS faz upsert
-- pelo documento (CPF/CNPJ): documento desconhecido nasce PROVISORIO em vez de
-- perder a venda; o console promove para ATIVO depois.

CREATE TABLE cliente_final (
    id BIGSERIAL PRIMARY KEY,
    empresa_id BIGINT NOT NULL REFERENCES empresa(id),
    -- Somente digitos: CPF (11) ou CNPJ (14). O digito verificador e conferido
    -- na aplicacao (DocumentoFiscal); o banco garante o formato basico.
    documento TEXT NOT NULL CHECK (documento ~ '^[0-9]{11}$' OR documento ~ '^[0-9]{14}$'),
    nome TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PROVISORIO'
        CHECK (status IN ('PROVISORIO', 'ATIVO', 'INATIVO')),
    -- Identificador do cliente no ERP: permite resolver o evento sem documento
    -- quando o cadastro ja foi sincronizado.
    cliente_externo_id TEXT,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_cliente_final_empresa_documento UNIQUE (empresa_id, documento),
    CONSTRAINT uq_cliente_final_empresa_externo UNIQUE (empresa_id, cliente_externo_id)
);

CREATE INDEX ix_cliente_final_empresa ON cliente_final (empresa_id);

ALTER TABLE pedido ADD COLUMN cliente_id BIGINT REFERENCES cliente_final(id);
CREATE INDEX ix_pedido_cliente ON pedido (cliente_id);

COMMENT ON TABLE cliente_final IS
    'Cadastro do cliente final por empresa; criado PROVISORIO pelo evento e promovido no console';
COMMENT ON COLUMN cliente_final.documento IS 'CPF (11) ou CNPJ (14) so com digitos, validado na aplicacao';
COMMENT ON COLUMN cliente_final.cliente_externo_id IS 'Id do cliente no ERP de origem (opcional, unico por empresa)';
COMMENT ON COLUMN pedido.cliente_id IS
    'FK para cliente_final; pedido.cliente continua o snapshot textual recebido do ERP';
