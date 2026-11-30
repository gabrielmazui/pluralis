CREATE TABLE rascunhos_pei (
    crianca_id uuid NOT NULL REFERENCES criancas(id) ON DELETE CASCADE,
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    ano smallint NOT NULL CHECK (ano BETWEEN 2000 AND 2200),
    semestre smallint NOT NULL CHECK (semestre IN (1, 2)),
    conteudo text NOT NULL,
    versao bigint NOT NULL DEFAULT 1,
    atualizado_em timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (crianca_id, usuario_id, ano, semestre)
);

CREATE TABLE relatorios_registros (
    id uuid PRIMARY KEY,
    crianca_id uuid NOT NULL REFERENCES criancas(id) ON DELETE CASCADE,
    criado_por_id uuid REFERENCES usuarios(id) ON DELETE SET NULL,
    meses smallint NOT NULL CHECK (meses BETWEEN 1 AND 6),
    inicio timestamptz NOT NULL,
    fim timestamptz NOT NULL,
    expira_em timestamptz NOT NULL,
    estado text NOT NULL CHECK (estado IN ('pendente', 'processando', 'pronto', 'falhou')),
    usar_ia boolean NOT NULL DEFAULT false,
    resultado text,
    erro text,
    tentativa_id uuid,
    prazo_tentativa timestamptz,
    CHECK ((estado = 'pronto') = (resultado IS NOT NULL)),
    CHECK ((estado = 'processando') = (tentativa_id IS NOT NULL AND prazo_tentativa IS NOT NULL))
);

CREATE INDEX idx_relatorios_crianca ON relatorios_registros (crianca_id, fim DESC);
CREATE INDEX idx_relatorios_expira ON relatorios_registros (expira_em);
CREATE INDEX idx_relatorios_fila ON relatorios_registros (fim) WHERE estado IN ('pendente', 'processando');
CREATE UNIQUE INDEX uq_relatorio_em_geracao ON relatorios_registros (crianca_id)
    WHERE estado IN ('pendente', 'processando');
