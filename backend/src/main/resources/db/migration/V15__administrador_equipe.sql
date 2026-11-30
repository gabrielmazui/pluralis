ALTER TABLE equipe_crianca
    ADD COLUMN administrador boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT chk_administrador_equipe_ativo
        CHECK (NOT administrador OR (NOT coordenador AND status = 'ativo'));
