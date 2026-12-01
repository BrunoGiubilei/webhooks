CREATE TABLE webhook (
    id              BIGSERIAL PRIMARY KEY,
    empresa         TEXT        NOT NULL,
    erp             TEXT        NOT NULL,
    evento          TEXT        NOT NULL,
    hash_body       CHAR(64)    NOT NULL,           -- SHA-256 do body, para detectar duplicado de negócio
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

    -- reentrega do Kafka = mesma partição + mesmo offset
    CONSTRAINT uq_webhook_kafka UNIQUE (kafka_particao, kafka_offset)
);

-- busca de duplicado de negócio (mesmo evento reenviado pelo ERP)
CREATE INDEX ix_webhook_dedup ON webhook (empresa, erp, evento, hash_body);

-- busca de pendentes/retentativas
CREATE INDEX ix_webhook_fila ON webhook (agendado_para) WHERE status IN (1, 4);
