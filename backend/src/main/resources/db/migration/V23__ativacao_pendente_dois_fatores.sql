ALTER TABLE usuarios
    ADD COLUMN dois_fatores_pendente boolean NOT NULL DEFAULT false;

UPDATE usuarios
SET dois_fatores_pendente = true, dois_fatores = false
WHERE dois_fatores AND email_verificado_em IS NULL;
