CREATE TABLE sessoes_lembradas (
    token_hash text PRIMARY KEY,
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    expira_em timestamptz NOT NULL
);

CREATE INDEX idx_sessoes_lembradas_expira_em ON sessoes_lembradas (expira_em);
CREATE INDEX idx_sessoes_lembradas_usuario ON sessoes_lembradas (usuario_id);
