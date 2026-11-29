-- Global glossary terms (crianca_id IS NULL, require direct DB insert)
-- Run with:
--   docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < scripts/seed_extras.sql

INSERT INTO termos_glossario (id, crianca_id, termo, definicao, criado_por_id, criado_em, atualizado_em)
SELECT
  gen_random_uuid(),
  NULL,
  t.termo,
  t.definicao,
  u.id,
  NOW(),
  NOW()
FROM (VALUES
  ('CAA', 'Comunicação Alternativa e Aumentativa: conjunto de técnicas, estratégias e tecnologias que complementam ou substituem a fala de pessoas com dificuldades de comunicação oral.'),
  ('PECS', 'Picture Exchange Communication System: sistema de comunicação por troca de figuras desenvolvido para crianças com autismo, baseado em ABA, que ensina a iniciativa comunicativa.'),
  ('TEACCH', 'Treatment and Education of Autistic and related Communication-handicapped Children: abordagem estruturada de educação especial que utiliza organização visual do ambiente e das tarefas.'),
  ('Comunicação Funcional', 'Comunicação que serve a um propósito real no cotidiano da pessoa, como pedir, recusar, comentar, cumprimentar — em oposição a respostas treinadas sem generalização.'),
  ('Habilidade Adaptativa', 'Conjunto de competências práticas, sociais e conceituais necessárias para funcionar de forma independente no dia a dia, como higiene, uso de dinheiro e comunicação social.')
) AS t(termo, definicao)
CROSS JOIN (
  SELECT id FROM usuarios
  WHERE email IN ('ana@pluralis.test', 'ana@caa.dev')
  ORDER BY (email = 'ana@pluralis.test') DESC
  LIMIT 1
) u
WHERE NOT EXISTS (
  SELECT 1 FROM termos_glossario tg WHERE tg.crianca_id IS NULL AND LOWER(tg.termo) = LOWER(t.termo)
);

-- Sample attachments (images from picsum.photos — stable seed URLs).
-- The encrypted child names cannot be queried from SQL. Pass UUIDs obtained
-- through the API with psql -v sofia_id=UUID -v miguel_id=UUID to add the images.
-- These attach to the first 4 registros of Sofia's feed
\if :{?sofia_id}
WITH sofia_registros AS (
  SELECT r.id, row_number() OVER (ORDER BY r.criado_em) AS rn
  FROM registros r
  WHERE r.crianca_id = :'sofia_id'::uuid
  ORDER BY r.criado_em, r.id
  LIMIT 4
)
INSERT INTO anexos (id, registro_id, url, tipo, nome_arquivo, mime_type, criado_em)
SELECT
  gen_random_uuid(),
  sr.id,
  'https://picsum.photos/seed/' || (100 + sr.rn) || '/800/600',
  'imagem',
  NULL,
  'image/jpeg',
  NOW()
FROM sofia_registros sr;
\endif

-- Image attachments for Miguel's first 3 registros
\if :{?miguel_id}
WITH miguel_registros AS (
  SELECT r.id, row_number() OVER (ORDER BY r.criado_em) AS rn
  FROM registros r
  WHERE r.crianca_id = :'miguel_id'::uuid
  ORDER BY r.criado_em, r.id
  LIMIT 3
)
INSERT INTO anexos (id, registro_id, url, tipo, nome_arquivo, mime_type, criado_em)
SELECT
  gen_random_uuid(),
  mr.id,
  'https://picsum.photos/seed/' || (200 + mr.rn) || '/800/600',
  'imagem',
  NULL,
  'image/jpeg',
  NOW()
FROM miguel_registros mr;
\endif
