CREATE TABLE termos_glossario_pessoal (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    termo varchar(120) NOT NULL CHECK (btrim(termo) <> ''),
    definicao text NOT NULL CHECK (btrim(definicao) <> ''),
    criado_em timestamptz NOT NULL DEFAULT now(),
    atualizado_em timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_glossario_pessoal
    ON termos_glossario_pessoal (usuario_id, lower(termo));

CREATE TRIGGER trg_glossario_pessoal_atualizado_em
    BEFORE UPDATE ON termos_glossario_pessoal
    FOR EACH ROW EXECUTE FUNCTION atualizar_atualizado_em();
