CREATE TABLE tokens_revogados (
    token_hash CHAR(64) PRIMARY KEY,
    expira_em TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_tokens_revogados_expiracao ON tokens_revogados (expira_em);
CREATE INDEX idx_arquivos_url ON arquivos (url);
CREATE INDEX idx_anexos_url ON anexos (url);
CREATE INDEX idx_criancas_foto_url ON criancas (foto_url);
CREATE INDEX idx_usuarios_foto_url ON usuarios (foto_url);

ALTER TABLE arquivos ADD COLUMN vinculado BOOLEAN NOT NULL DEFAULT false;
UPDATE arquivos a SET vinculado = true WHERE
    EXISTS (SELECT 1 FROM anexos x WHERE x.url = a.url)
    OR EXISTS (SELECT 1 FROM criancas c WHERE c.foto_url = a.url)
    OR EXISTS (SELECT 1 FROM usuarios u WHERE u.foto_url = a.url);

CREATE FUNCTION marcar_arquivo_vinculado() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_TABLE_NAME = 'anexos' THEN
        UPDATE arquivos SET vinculado = true WHERE url = NEW.url AND NOT vinculado;
    ELSE
        UPDATE arquivos SET vinculado = true WHERE url = NEW.foto_url AND NOT vinculado;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER vincular_anexo AFTER INSERT OR UPDATE OF url ON anexos
    FOR EACH ROW EXECUTE FUNCTION marcar_arquivo_vinculado();
CREATE TRIGGER vincular_foto_crianca AFTER INSERT OR UPDATE OF foto_url ON criancas
    FOR EACH ROW EXECUTE FUNCTION marcar_arquivo_vinculado();
CREATE TRIGGER vincular_foto_usuario AFTER INSERT OR UPDATE OF foto_url ON usuarios
    FOR EACH ROW EXECUTE FUNCTION marcar_arquivo_vinculado();
