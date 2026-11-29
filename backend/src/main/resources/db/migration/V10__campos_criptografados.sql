ALTER TABLE criancas DROP CONSTRAINT chk_data_nascimento_valida;
ALTER TABLE criancas
    ALTER COLUMN nome TYPE text,
    ALTER COLUMN data_nascimento TYPE text USING to_char(data_nascimento, 'YYYY-MM-DD'),
    ALTER COLUMN diagnostico TYPE text,
    ALTER COLUMN cid_10 TYPE text;
ALTER TABLE documentos_pei ALTER COLUMN conteudo TYPE text USING conteudo::text;
ALTER TABLE arquivos ALTER COLUMN nome_arquivo TYPE text;
ALTER TABLE anexos ALTER COLUMN nome_arquivo TYPE text;

CREATE TABLE chave_dados_verificacao (
    id integer PRIMARY KEY CHECK (id = 1),
    valor text NOT NULL
);
