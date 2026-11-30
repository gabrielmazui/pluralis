CREATE TABLE versoes_pei (
    id uuid PRIMARY KEY,
    crianca_id uuid NOT NULL REFERENCES criancas(id) ON DELETE CASCADE,
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    ano smallint NOT NULL,
    semestre smallint NOT NULL,
    conteudo text NOT NULL,
    criado_em timestamptz NOT NULL DEFAULT now(),
    expira_em timestamptz NOT NULL DEFAULT (now() + interval '1 year')
);

CREATE INDEX idx_versoes_pei_autor ON versoes_pei (crianca_id, usuario_id, criado_em DESC);
CREATE INDEX idx_versoes_pei_expiracao ON versoes_pei (expira_em);
