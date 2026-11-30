CREATE TABLE transcricoes_audio (
    arquivo_id uuid PRIMARY KEY REFERENCES arquivos(id) ON DELETE CASCADE,
    estado text NOT NULL CHECK (estado IN ('pendente', 'processando', 'pronta', 'falhou')),
    texto text,
    motivo text CHECK (motivo IN ('limite', 'invalido', 'temporario')),
    tentativa_id uuid,
    prazo_tentativa timestamptz,
    atualizado_em timestamptz NOT NULL DEFAULT now(),
    CHECK ((estado = 'pronta') = (texto IS NOT NULL)),
    CHECK ((estado = 'processando') = (tentativa_id IS NOT NULL AND prazo_tentativa IS NOT NULL))
);

CREATE INDEX idx_transcricoes_pendentes ON transcricoes_audio (atualizado_em)
    WHERE estado IN ('pendente', 'processando');
