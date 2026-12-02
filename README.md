# Pluralis

Rede intersetorial de apoio ao desenvolvimento da criança. O Pluralis aproxima
família, escola e profissionais para compartilhar registros e acompanhar o
desenvolvimento da criança.

## Requisitos

### Frontend

* Node.js 24.21.0
* npm 11.19.0
* Angular CLI 22.1.7

### Backend

* Java 21
* Spring Boot 4.1.1
* Gradle 9.7.1

### App

* Flutter 3.47.2
* Dart 3.13.2
* FVM

### Docker

* Docker Desktop
* Node.js para gerar a chave local na primeira execução

---

## Estrutura

```text
pluralis/
├── app/                 # Flutter
├── frontend/            # Angular
├── backend/             # Spring Boot
├── docker-compose.yml
└── README.md
```

---

## Docker

### Abrir no localhost

Com o Docker Desktop aberto, execute na raiz do projeto. No PowerShell:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
node scripts/create-data-key.mjs
```

Se você acabou de criar o `.env`, substitua o valor de exemplo de
`JWT_SECRET` por um segredo aleatório. Para gerar um valor no terminal:

```bash
node -e "console.log(require('node:crypto').randomBytes(32).toString('base64'))"
```

No Linux ou macOS, o equivalente à cópia acima é
`test -f .env || cp .env.example .env`. Se já tem um `.env` funcional e
dados existentes, mantenha a chave de criptografia e as credenciais do banco.

Depois suba o ambiente de desenvolvimento:

```bash
docker compose up -d --build
```

Abra **http://localhost:4200**. O Docker instala as dependências dentro das
imagens e inicia PostgreSQL, Spring, Angular e os dados de demonstração.
Para abrir em localhost, basta o Compose padrão. O passo de publicação com
HTTPS está no [README do backend](backend/README.md#publicar-com-https).

### Parar os containers

```bash
docker compose down
```

### Ver status dos containers

```bash
docker compose ps
```

### Ver logs

```bash
docker compose logs
```

Logs apenas do backend:

```bash
docker compose logs backend
```

Logs apenas do frontend:

```bash
docker compose logs frontend
```

---

## Frontend — Angular

Para rodar o Angular sem Docker:

```bash
cd frontend
npm ci
npm start
```

A aplicação estará disponível em:

```text
http://localhost:4200
```

---

## Backend — Spring Boot

Para rodar o Spring Boot sem Docker, siga as [instruções de execução local
do backend](backend/README.md#executar-o-backend-localmente). O backend usa
`http://localhost:8080`.

---

## App — Flutter

O aplicativo Android e iOS usa a mesma interface web e o mesmo servidor do
Pluralis. Ele não é executado pelo Docker. Consulte o [guia do aplicativo](app/README.md)
para gerar o APK, rodar no iPhone e testar permissões e exportações.

Entre na pasta:

```bash
cd app
```

### Ver dispositivos disponíveis

```bash
fvm flutter devices
```

### Rodar o aplicativo

```bash
fvm flutter run
```

### Android Studio

Para simular o aplicativo Android:

1. Abra o **Android Studio**.
2. Abra o **Device Manager**.
3. Crie ou inicie um Android Virtual Device (emulador).
4. Com o emulador aberto, execute:

```bash
fvm flutter run
```

Também é possível selecionar o dispositivo pelo VS Code e executar pelo modo de debug.

### iOS

No macOS, com Xcode instalado e um iPhone ou simulador disponível:

```bash
fvm flutter devices
```

Depois:

```bash
fvm flutter run
```

---

## Portas

| Serviço     | Porta |
| ----------- | ----: |
| Angular     |  4200 |
| Spring Boot |  8080 |
| Flutter     |     — |

---

## Execução recomendada

Para desenvolvimento completo usando Docker, siga [Abrir no localhost](#abrir-no-localhost).

O Flutter deve ser executado separadamente com:

```bash
cd app
fvm flutter run
```

## Documentos da criança

Na aba **Documentos**, profissionais da equipe podem baixar os relatórios compartilhados e manter seu próprio rascunho de PEI por ano e semestre. Administradores e coordenadores profissionais podem gerar ou excluir relatórios. É possível escolher de um a seis meses. O relatório inclui textos e transcrições disponíveis no momento da geração.

Os relatórios expiram após 90 dias por padrão. Para ajustar o prazo, configure `REPORT_RETENTION_DAYS` no `.env` e recrie o backend. O PEI compartilhado anterior é usado como ponto de partida quando existe. O próximo salvamento cria o rascunho pessoal do profissional.

O editor de PEI salva o rascunho automaticamente. A ação **Salvar versão** guarda uma cópia pessoal por um ano. No histórico, é possível baixar a cópia em PDF ou carregá-la como rascunho do período para continuar editando.

Com a IA online ativa, o profissional pode escolher um relatório pronto da equipe para gerar sugestões no PEI. A geração usa os registros do relatório e os campos do modelo de PEI como referência para propor objetivos, adaptações e acompanhamento. As propostas ficam salvas para revisão no rascunho pessoal. Aceitar um complemento adiciona um subtópico ao tópico escolhido. Cada sugestão pode ser ajustada, aceita ou descartada.

O Compose padrão gera os relatórios em ordem cronológica. Para oferecer também uma síntese do período, suba o serviço local de IA junto com os arquivos Compose que você já utiliza.

```bash
docker compose -f docker-compose.yml -f docker-compose.report-ai.yml up -d --build
```

Configure REPORT_AI_API_KEY no .env do servidor com uma chave da Groq. Com dados fictícios, habilite REPORT_AI_ALLOW_RECORDS=true para testar. A opção envia trechos de registros e transcrições ao provedor, inclusive texto que pode identificar pessoas. Para uso real, habilite somente após validar as condições de tratamento de dados. O relatório sintetiza os registros em português brasileiro, organiza as observações por tema e vincula os tópicos às fontes; o formato cronológico funciona sem API.
