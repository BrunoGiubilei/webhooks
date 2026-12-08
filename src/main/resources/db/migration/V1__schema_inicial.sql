-- V1: o schema que existia antes do Flyway (era db/init/01-webhook.sql + 02-cliente.sql).
--
-- Em banco que ja tem estas tabelas, spring.flyway.baseline-on-migrate=true com
-- baseline-version=1 marca esta versao como aplicada SEM executar (o passado nao
-- se reescreve). Em banco vazio ela roda e depois a V2 entra em cima.
--
-- Regra de ouro do Flyway: migracao aplicada nunca e editada (o checksum muda e
-- ele recusa). Correcao vira V3, V4...

CREATE TABLE webhook (
    id              BIGSERIAL PRIMARY KEY,
    empresa         TEXT        NOT NULL,
    erp             TEXT        NOT NULL,
    evento          TEXT        NOT NULL,
    hash_body       CHAR(64)    NOT NULL,           -- SHA-256 do body, para detectar duplicado de negocio
    request         TEXT        NOT NULL,
    response        TEXT,
    status          SMALLINT    NOT NULL DEFAULT 1
                    CHECK (status BETWEEN 1 AND 5), -- 1 pendente, 2 iniciado, 3 sucesso, 4 erro, 5 cancelado (duplicado)
    tentativas      INT         NOT NULL DEFAULT 0,
    agendado_para   TIMESTAMPTZ NOT NULL DEFAULT now(),
    kafka_particao  INT         NOT NULL,
    kafka_offset    BIGINT      NOT NULL,
    criado_em       TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em   TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- reentrega do Kafka = mesma particao + mesmo offset
    CONSTRAINT uq_webhook_kafka UNIQUE (kafka_particao, kafka_offset)
);

-- busca de duplicado de negocio (mesmo evento reenviado pelo ERP)
CREATE INDEX ix_webhook_dedup ON webhook (empresa, erp, evento, hash_body);

-- busca de pendentes/retentativas
CREATE INDEX ix_webhook_fila ON webhook (agendado_para) WHERE status IN (1, 4);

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
