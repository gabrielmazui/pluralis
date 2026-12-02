DROP INDEX uq_usuarios_email_normalizado;
CREATE UNIQUE INDEX uq_usuarios_email_tipo_ativo
    ON usuarios (lower(email), tipo_usuario) WHERE excluido_em IS NULL;
