ALTER TABLE mensagens_chat ADD COLUMN somente_profissionais boolean NOT NULL DEFAULT TRUE;
ALTER TABLE mensagens_chat ALTER COLUMN somente_profissionais SET DEFAULT FALSE;

UPDATE equipe_crianca SET pode_ver_chat = TRUE WHERE papel = 'responsavel';
