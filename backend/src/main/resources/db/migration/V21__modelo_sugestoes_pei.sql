ALTER TABLE sugestoes_pei ADD COLUMN revisao smallint NOT NULL DEFAULT 1;
DROP INDEX uq_sugestoes_pei_relatorio;
CREATE UNIQUE INDEX uq_sugestoes_pei_relatorio
    ON sugestoes_pei(crianca_id,usuario_id,ano,semestre,relatorio_id,revisao) WHERE estado <> 'falhou';
