CREATE TABLE sugestoes_pei (
    id uuid PRIMARY KEY,
    crianca_id uuid NOT NULL REFERENCES criancas(id) ON DELETE CASCADE,
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    relatorio_id uuid NOT NULL,
    ano smallint NOT NULL,
    semestre smallint NOT NULL,
    estado text NOT NULL DEFAULT 'pendente' CHECK (estado IN ('pendente','processando','pronto','falhou')),
    tentativa uuid,
    prazo timestamptz,
    resultado text,
    criado_em timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_sugestoes_pei_ativas
    ON sugestoes_pei(crianca_id,usuario_id,ano,semestre) WHERE estado IN ('pendente','processando');
CREATE UNIQUE INDEX uq_sugestoes_pei_relatorio
    ON sugestoes_pei(crianca_id,usuario_id,ano,semestre,relatorio_id) WHERE estado <> 'falhou';
