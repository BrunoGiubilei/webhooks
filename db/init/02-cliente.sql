-- Segredo HMAC por cliente (empresa + ERP).
-- Em producao o segredo fica em cofre/KMS, nunca em texto puro no banco:
-- aqui e estudo local. A API mascara o valor nas listagens.
CREATE TABLE cliente (
    id            BIGSERIAL PRIMARY KEY,
    empresa       TEXT NOT NULL,
    erp           TEXT NOT NULL,
    segredo       TEXT NOT NULL,
    ativo         BOOLEAN NOT NULL DEFAULT true,
    criado_em     TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_cliente_empresa_erp UNIQUE (empresa, erp)
);
