ALTER TABLE usuarios
    ADD COLUMN email_verificado_em timestamptz,
    ADD COLUMN dois_fatores boolean NOT NULL DEFAULT false,
    ADD COLUMN versao_sessao bigint NOT NULL DEFAULT 0;

CREATE TABLE codigos_email (
    id uuid PRIMARY KEY,
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    finalidade text NOT NULL CHECK (finalidade IN ('LOGIN', 'ATIVAR_2FA', 'RECUPERAR')),
    codigo_mac text NOT NULL,
    expira_em timestamptz NOT NULL,
    reenviar_apos timestamptz NOT NULL,
    tentativas integer NOT NULL CHECK (tentativas BETWEEN 0 AND 5),
    usado boolean NOT NULL DEFAULT false,
    lembrar boolean NOT NULL DEFAULT false,
    UNIQUE (usuario_id, finalidade)
);

CREATE TABLE autorizacoes_redefinicao (
    token_hash text PRIMARY KEY,
    usuario_id uuid NOT NULL UNIQUE REFERENCES usuarios(id) ON DELETE CASCADE,
    expira_em timestamptz NOT NULL
);
