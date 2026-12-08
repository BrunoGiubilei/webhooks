-- V4: "cliente" era ambiguo. A tabela guarda a credencial da INTEGRACAO
-- (empresa + ERP + segredo HMAC), nao o cliente final de um pedido.
-- Renomeia tabela, constraints e sequence; o historico V1-V3 fica intacto
-- (migracao aplicada nunca e editada). pedido.cliente continua sendo o
-- cliente final da venda, agora sem colisao de nome.

ALTER TABLE cliente RENAME TO integracao;

ALTER TABLE integracao RENAME CONSTRAINT cliente_pkey TO integracao_pkey;
ALTER TABLE integracao RENAME CONSTRAINT uq_cliente_empresa_erp TO uq_integracao_empresa_erp;
ALTER TABLE integracao RENAME CONSTRAINT cliente_empresa_id_fkey TO integracao_empresa_id_fkey;
ALTER TABLE integracao RENAME CONSTRAINT cliente_erp_id_fkey TO integracao_erp_id_fkey;
ALTER SEQUENCE cliente_id_seq RENAME TO integracao_id_seq;

COMMENT ON TABLE integracao IS
    'Par empresa/ERP que se conecta a plataforma, com o segredo HMAC de entrada';
COMMENT ON COLUMN pedido.cliente IS
    'Nome do cliente final vindo do ERP (texto livre, sem FK: o ERP e a fonte da verdade)';
