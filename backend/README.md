# Backend — Pluralis

API REST em Spring Boot com autenticação JWT e autorização por vínculo com cada criança.

## Requisitos

- Java 21
- PostgreSQL 18

Não é necessário instalar o Gradle globalmente, pois o projeto inclui o Gradle
Wrapper.

## Executar com Docker

Siga [Abrir no localhost](../README.md#abrir-no-localhost) no README principal.

## Executar o backend localmente

O backend precisa de um PostgreSQL. Para iniciar somente o banco pelo Docker,
execute na raiz do projeto:

```bash
docker compose up -d postgres
```

Depois, disponibilize `DATA_ENCRYPTION_KEY` no ambiente do processo Java e use
as credenciais do seu PostgreSQL. A execução direta do Spring não lê o `.env`
do Compose automaticamente. Entre na pasta do backend e inicie a aplicação.

No Windows:

```powershell
cd backend
.\gradlew.bat bootRun
```

No Linux ou macOS:

```bash
cd backend
./gradlew bootRun
```

O backend estará disponível em `http://localhost:8080`.

Por padrão, a execução local usa o banco `pluralis_db`, usuário `pluralis_user` e senha
`pluralis_password` em `localhost:5432`. Esses valores podem ser alterados pelas
variáveis `DB_URL`, `POSTGRES_USER`, `POSTGRES_PASSWORD` e `JWT_SECRET`.

## Testes

No Windows:

```powershell
.\gradlew.bat test
```

No Linux ou macOS:

```bash
./gradlew test
```

## Autenticação

O login e o cadastro enviam o JWT no cookie `pluralis_session`, com `HttpOnly`.
O login tem duração de 8 horas por padrão (`JWT_EXPIRATION_MINUTES=480`).
Antes de fazer uma requisição que altera dados, obtenha o cookie
`XSRF-TOKEN` em `GET /api/auth/csrf` e envie seu valor no cabeçalho
`X-XSRF-TOKEN`. O Angular faz isso com o suporte nativo a XSRF.
`POST /api/auth/logout` revoga o JWT no banco e expira o cookie de sessão.

Clientes que já possuem um JWT também podem usar este cabeçalho:

```text
Authorization: Bearer <accessToken>
```

## Criptografia de dados

Na raiz do projeto, execute uma vez:

```sh
node scripts/create-data-key.mjs
```

A chave AES de 32 bytes fica em `DATA_ENCRYPTION_KEY` no `.env`, ignorado
pelo Git. O Compose passa o valor ao Spring. Ao executar o Spring diretamente,
forneça a mesma variável no ambiente do processo. Se estiver atualizando a
configuração anterior, o comando reaproveita a chave de
`secrets/data-encryption.key` quando ela existe. Também é possível indicar
outro caminho com `node scripts/create-data-key.mjs /caminho/da/chave`.

Nunca substitua a chave de um banco existente. Guarde uma cópia separada e
protegida para recuperar um backup. Em produção, injete a variável pelo
gerenciador de segredos do ambiente, se disponível. Quem tem acesso de
administração ao Docker pode inspecionar as variáveis do contêiner.

O Spring usa AES-GCM para proteger o nome, a data de nascimento, as
observações, o diagnóstico e o CID das crianças, o texto do chat, os registros,
comentários, anotações e documentos PEI, os nomes de anexos e o conteúdo dos
uploads locais. IDs, datas dos eventos, permissões, categorias, tipos e
referências aos anexos continuam disponíveis para consulta. URLs externas e
arquivos exportados pelo usuário ficam fora dessa criptografia.

Na primeira inicialização com esta versão, o Flyway converte os campos e a
migração Java protege os registros e uploads existentes, mantendo as URLs.
Para atualizar uma instalação existente, pare a versão antiga, faça backup
coordenado do banco e dos uploads, e guarde a chave separadamente antes de
subir a nova versão. O aplicativo verifica a chave ao iniciar. Cópias antigas
e o histórico físico do banco (como WAL, snapshots e backups anteriores) não
são reescritos por essa migração. Mantenha esses meios protegidos ou restaure
uma exportação nova em armazenamento protegido conforme a política do ambiente.

## Transcrição de áudio

No player de um áudio anexado a um registro ou ao chat, clique em
**Transcrição → Gerar transcrição**. O backend enfileira a solicitação no
PostgreSQL e consulta o resultado em segundo plano. Áudios de até 15 minutos
e 50 MB podem ser transcritos, inclusive anexos que já existiam.

O serviço `transcriber` do Compose usa faster-whisper e o modelo Whisper
multilíngue `base` em CPU. A imagem baixa o modelo durante o build. Em
execução, o serviço usa uma rede interna e não expõe porta no host.
O áudio é aberto pelo backend e enviado ao transcritor nessa rede, sem
envio a um provedor externo. O texto fica criptografado no banco com
a mesma chave dos uploads e segue as mesmas permissões do áudio.

O texto é vinculado ao ID do arquivo. Solicitações repetidas usam a mesma
transcrição. Para iniciar o backend fora do Compose com geração habilitada,
configure `TRANSCRIPTION_URL` com o endereço de um transcritor acessível
apenas pelo backend. Sem essa variável, transcrições existentes continuam
disponíveis e a geração fica desativada.

## Backup diário

O serviço `backup` faz a primeira cópia ao subir e, depois, uma por dia
às 00h UTC (21h do dia anterior em Brasília). Cada pasta de data UTC
contém um dump do PostgreSQL e um arquivo compactado dos uploads. Se
uma cópia falhar, o serviço tenta novamente em cinco minutos.

Gere um par de chaves com `age-keygen -o pluralis-backup.key` em um
local protegido fora do repositório. No `.env`, configure
`BACKUP_AGE_RECIPIENT` com a chave **pública** exibida pelo comando
e adicione `backup` a `COMPOSE_PROFILES`. Depois execute
`docker compose up -d backup`, acrescentando os mesmos argumentos
`-p` e `-f` usados na instalação, se houver. Use
`docker compose logs backup` para ver o resultado.

Defina `BACKUP_DIR` para escolher a pasta no host. O padrão é
`./backups`. Com `docker-compose.production.yml`, use
`PRODUCTION_BACKUP_DIR` (padrão `./backups-production`) para manter
as cópias de produção em uma pasta própria. Restrinja o acesso e mantenha uma cópia
em outro dispositivo ou armazenamento protegido e acompanhe o espaço.
O serviço mantém as sete cópias diárias completas mais recentes. Depois
que a oitava fica pronta, ele remove a mais antiga. Se a cópia do dia
falhar, as anteriores são preservadas.
Para desativar, execute `docker compose --profile backup stop backup`
e remova `backup` de `COMPOSE_PROFILES`.

O script usa `pg_dump --format=custom` para obter uma cópia consistente do
banco e, em seguida, lê o volume de uploads montado somente para leitura.
Os dois fluxos passam pelo `age` antes de serem gravados no host. A pasta
final só aparece quando ambos os arquivos estão prontos. O banco e os
uploads são capturados em momentos diferentes. Para uma cópia coordenada
antes de uma migração, interrompa as gravações durante toda a operação.

Para testar uma restauração, use outra instalação Compose com um banco
e um volume de uploads vazios, o backend e o seed parados, e a
`DATA_ENCRYPTION_KEY` original. Em um shell Bash, com `age` instalado,
execute a partir da raiz do projeto, ajustando os caminhos e os
argumentos Compose para apontar para a instalação de teste:

```bash
set -o pipefail
docker compose up -d --wait postgres
age -d -i /caminho/seguro/pluralis-backup.key /caminho/backup/postgres.dump.age |
  docker compose exec -T postgres sh -c 'pg_restore --exit-on-error -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
age -d -i /caminho/seguro/pluralis-backup.key /caminho/backup/uploads.tar.gz.age |
  docker compose run --rm -T --no-deps --entrypoint tar backend -xzf - -C /var/uploads
```

Só prossiga se ambos os comandos de restauração terminarem com sucesso.
Suba o backend e confirme que registros e anexos abrem. Guarde a chave
privada do `age` e a `DATA_ENCRYPTION_KEY` fora do backup, em local
protegido, pois ambas são necessárias para recuperar os dados.

## Publicar com HTTPS

Configure `PLURALIS_DOMAIN`, `POSTGRES_PASSWORD`, um `JWT_SECRET` aleatório
e o segredo de criptografia. A partir da raiz:

```sh
docker compose -p pluralis-prod -f docker-compose.yml -f docker-compose.production.yml up -d --build
```

Aponte o DNS do domínio para o servidor e permita o acesso às portas 80 e 443.

No Cloudflare Tunnel, encaminhe `*.seu-dominio` ao mesmo Caddy
(`http://frontend:80`), mantendo o host original. Assim, os subdomínios
extras que chegam ao Caddy são redirecionados ao domínio principal sem
perder o caminho ou os parâmetros. O host `www` continua servindo a
página pública. Para acesso HTTPS direto, sem o túnel, o redirecionamento
de subdomínios exige TLS válido antes de a requisição chegar ao Caddy.
O Caddy serve o Angular, obtém o certificado TLS e encaminha `/api` ao Spring.
O Spring e o PostgreSQL ficam na rede interna. O seed de demonstração fica
inativo por padrão, e o cookie exige HTTPS.

Para reaproveitar uma instalação, use o nome de projeto Compose e as
credenciais do banco existentes. O nome antigo `CAA_DOMAIN` ainda é aceito.
Para usar o Spring local com o banco anterior, indique seus valores em
`DB_URL`, `POSTGRES_USER` e `POSTGRES_PASSWORD`.

## Rotas iniciais

### Saúde e diagnóstico

| Método | Rota | Acesso | Uso |
| --- | --- | --- | --- |
| GET | `/api/health` | Público | Saúde geral, incluindo banco e espaço em disco |
| GET | `/api/health/liveness` | Público | Verifica se a aplicação está viva, independentemente do banco |
| GET | `/api/health/readiness` | Público | Verifica se está pronta para receber tráfego e se o banco responde |
| GET | `/api/info` | JWT | Nome, versão e data da compilação |
| GET | `/api/metrics` | JWT + perfil dev | Lista métricas disponíveis |
| GET | `/api/metrics/jvm.memory.used` | JWT + perfil dev | Memória utilizada pela JVM |
| GET | `/api/metrics/http.server.requests` | JWT + perfil dev | Estatísticas das requisições; aparece após haver tráfego |
| GET | `/api/mappings` | JWT + perfil dev | Rotas registradas e métodos HTTP aceitos |

As rotas de saúde retornam o status, por exemplo `{"status":"UP"}`. A rota
geral também pode listar os grupos públicos `liveness` e `readiness`, sem expor
componentes ou detalhes internos.
`DOWN` e `OUT_OF_SERVICE` retornam HTTP 503. Uma falha no banco deixa a
readiness indisponível, sem transformar a liveness em uma falha que provoque
reinicializações desnecessárias. O Docker e o seed aguardam a readiness.
Durante a inicialização, antes do servidor abrir a porta, a conexão pode ser recusada.

Ative os diagnósticos adicionais somente no ambiente de desenvolvimento:

```powershell
$env:SPRING_PROFILES_ACTIVE = "dev"
.\gradlew.bat bootRun
```

Teste a saúde sem login:

```bash
curl -i http://localhost:8080/api/health/readiness
```

Para consultar diagnósticos no navegador, entre no frontend e abra
`/api/info` ou `/api/metrics` na mesma origem. No terminal, use um
arquivo temporário de cookies que recebeu a sessão no login:

```bash
curl --cookie cookies.txt http://localhost:8080/api/info
curl --cookie cookies.txt http://localhost:8080/api/metrics
```

As informações de build são geradas pelo Gradle em `bootRun` e `bootJar`.
Os endpoints de ambiente, configurações, heap dump e desligamento não são
expostos. As operações do Actuator são somente leitura; os diagnósticos não
alteram logs ou configurações em execução. Sem o perfil dev, métricas e
mapeamentos não são publicados via HTTP.

Erros que chegam ao fallback `/error`, incluindo URLs inexistentes, retornam JSON
com status, mensagem e caminho original. A página Whitelabel do Spring não é exposta.

### Autenticação

| Método | Rota | Uso |
| --- | --- | --- |
| `POST` | `/api/auth/register` | Criar conta profissional ou familiar |
| `POST` | `/api/auth/login` | Entrar e obter o token |
| `GET` | `/api/auth/me` | Consultar o perfil autenticado |

### Crianças e equipe

| Método | Rota | Uso |
| --- | --- | --- |
| `POST` | `/api/criancas` | Criar uma criança e seu primeiro vínculo |
| `GET` | `/api/criancas` | Listar crianças do usuário |
| `GET` | `/api/criancas/{criancaId}` | Consultar criança e permissões do vínculo |
| `GET` | `/api/criancas/{criancaId}/membros` | Listar equipe e familiares |
| `POST` | `/api/criancas/{criancaId}/membros` | Adicionar usuário já cadastrado à equipe |
| `DELETE` | `/api/criancas/{criancaId}/membros/{usuarioId}` | Remover um membro da equipe |
| `POST` | `/api/criancas/{criancaId}/sair` | Sair da equipe ou excluir a criança quando for o último membro |
| `PUT` | `/api/criancas/{criancaId}/meu-vinculo` | Alterar somente o próprio parentesco com a criança |

A data de nascimento, quando informada, deve estar entre a data atual e 100 anos atrás.
Datas futuras e idades acima de 100 anos são rejeitadas no cadastro e na edição.

Os vínculos da equipe são `profissional` ou `responsavel`. A especialidade fica
no perfil do profissional, enquanto responsáveis podem informar opcionalmente o
parentesco (mãe, pai ou outro). Criador, coordenadores e responsáveis podem
adicionar ou remover membros; essa permissão não concede acesso às demais
configurações da criança.

Cada criança possui exatamente um coordenador: inicialmente, é a pessoa que a
criou, seja profissional ou responsável. A coordenação não é oferecida no fluxo
normal de convite. Ao sair, o coordenador deve indicar outro membro ativo para
assumir. Se for o último membro, a confirmação da saída também exclui a criança
do sistema.

Quando um responsável cria uma criança, pode informar `relacaoResponsavel` e
`descricaoRelacao` no cadastro. O parentesco pertence ao vínculo entre aquele
usuário e aquela criança, não ao perfil global do responsável.

### Feed

| Método | Rota | Uso |
| --- | --- | --- |
| `GET` | `/api/criancas/{criancaId}/registros` | Listar feed visível ao usuário |
| `POST` | `/api/criancas/{criancaId}/registros` | Publicar para `todos` ou `profissionais` |
| `GET` | `/api/criancas/{criancaId}/registros/{registroId}/comentarios` | Listar comentários |
| `POST` | `/api/criancas/{criancaId}/registros/{registroId}/comentarios` | Comentar |

### Área profissional e apoio à família

| Método | Rota | Uso |
| --- | --- | --- |
| `GET/POST` | `/api/criancas/{criancaId}/chat` | Chat de grupo exclusivo dos profissionais |
| `GET/POST` | `/api/criancas/{criancaId}/anotacoes-pei` | Banco semestral de evidências para o PEI |
| `GET` | `/api/criancas/{criancaId}/glossario` | Glossário global e específico da criança |
| `POST` | `/api/criancas/{criancaId}/glossario` | Criar termo específico (profissionais) |

O feed aplica a visibilidade também ao acesso aos comentários. Familiares não acessam chat ou anotações do PEI, mesmo que conheçam os identificadores das rotas.

### Editor do PEI

O PEI é um documento único por criança, ano e semestre. A tela permite editar
os títulos, preencher os campos do modelo e ocultar partes sem apagar seus textos.
Registros anteriores permanecem disponíveis para consulta e cópia.

`GET/PUT /api/criancas/{criancaId}/pei?ano=2026&semestre=2` usa vínculo profissional.
A migração V8 cria documentos_pei, preservando anotacoes_pei. O corpo contém
`version` e `topics` (key, title, enabled, fields, selected). O salvamento é
condicional à versão: conflitos retornam 409, sem sobrescrever outro profissional.

A exportação preenche localmente o PDF-base de 12 páginas em frontend/public/pei.
Não envia dados a conversores externos. Mantém tabelas e elementos do modelo;
campos de exemplo são limpos, e textos grandes demais interrompem a exportação
com aviso. O usuário deve revisar os dados antes de assinar o documento.

Para atualizar o modelo, use scripts/prepare_pei_template.py com o PDF original
(requer PyMuPDF). O teste frontend/pei-qa.ts gera um PDF sintético para inspeção
e verifica a rejeição de texto que excede o espaço disponível.
