# SignSage Backend

A simplified document-signing backend (like DocuSign) built with Java 21, Spring Boot, and PostgreSQL.

This repository now includes:

- JWT-based authentication
- PDF document upload backed by AWS S3 (private bucket + presigned URLs)
- Send-to-signers flow with signing tokens and Spring Mail invitations

Future phases will add the public `/sign/{token}` endpoint, PDF signature merging, auto-finalization, audit trails, and AI-assisted contract features.

---

## Prerequisites

- **Java 21** (JDK)
- **Maven 3.9+**
- **Docker Desktop** or **Docker Engine** with Docker Compose

---

## Required environment variables

Copy `.env.example` to `.env` and fill in real values for anything marked `your_`.

| Variable | Purpose |
| --- | --- |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL connection |
| `JWT_SECRET` | HMAC secret for signing JWTs (must be ≥ 32 chars) |
| `JWT_EXPIRATION_MS` | JWT lifetime in milliseconds (default `86400000`) |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | AWS credentials for S3 |
| `AWS_REGION` | AWS region (e.g. `us-east-1`) |
| `S3_BUCKET_NAME` | Private S3 bucket for document storage |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP server for signing invitations |
| `MAIL_FROM` | `From` address used for all outbound emails |
| `MAIL_MOCK_MODE` | `true` logs emails instead of sending (default `true`); set `false` for real SMTP. When `false`, valid SMTP credentials must be configured or messages will fail to send |
| `FRONTEND_URL` | Base URL used in signing invitation links |
| `SERVER_PORT`, `SPRING_PROFILES_ACTIVE` | App port and active profile |

---

## Local development setup

### 1. Copy the example environment file

```bash
cp .env.example .env
```

Edit `.env` if you want to change ports, credentials, or third-party values (AWS, Mailtrap, etc.).

---

### 2. Start PostgreSQL (and pgAdmin)

```bash
docker compose up -d
```

This starts:

- `signsage-postgres` on `localhost:${DB_PORT}` (default `5432`)
- `signsage-pgadmin` on `localhost:${PGADMIN_PORT}` (default `5050`)

Wait for the Postgres healthcheck to pass:

```bash
docker compose ps
```

---

### 3. Run the Spring Boot app

Make the environment variables available to the app, then start it:

```bash
# macOS / Linux (recommended - handles special characters and spaces)
set -a && source .env && set +a

# One-liner alternative (does not handle spaces in values well)
export $(grep -v '^#' .env | xargs)

# Windows PowerShell
# Get-Content .env | ForEach-Object { if ($_ -match '^(.*?)=(.*)$') { [Environment]::SetEnvironmentVariable($matches[1], $matches[2], 'Process') } }

# Clean and start if you see missing-class or stale-dependency errors
mvn clean spring-boot:run

#kill -9 $(lsof -ti :8080)

# set -a; source .env; set +a; ENABLE_DEV_SEEDING=true mvn -q spring-boot:run

```

The app runs on `http://localhost:${SERVER_PORT}` (default `8080`) using the `dev` profile.

---

### 4. Verify the health endpoints

**Basic liveness:**

```bash
curl http://localhost:8080/api/health
```

Expected response:

```json
{ "status": "UP" }
```

**Database connectivity:**

```bash
curl http://localhost:8080/api/health/db
```

Expected response:

```json
{ "status": "UP", "database": "UP" }
```

---

## Example API flow

### Auth

```bash
# Register
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"name":"Ada","email":"ada@example.com","password":"password123"}'

# Login
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"ada@example.com","password":"password123"}'

# Me (use the token returned by login)
curl http://localhost:8080/api/auth/me \
  -H "Authorization: Bearer <token>"
```

### Documents

```bash
# Upload a PDF (must be logged in)
curl -X POST http://localhost:8080/api/documents \
  -H "Authorization: Bearer <token>" \
  -F "file=@contract.pdf" \
  -F "title=Contract"

# List documents
curl http://localhost:8080/api/documents \
  -H "Authorization: Bearer <token>"

# Get a 15-minute presigned URL for download
curl http://localhost:8080/api/documents/<id>/file \
  -H "Authorization: Bearer <token>"
```

### Signers

```bash
# Add signers
curl -X POST http://localhost:8080/api/documents/<id>/signers \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{"signers":[{"name":"Bob","email":"bob@example.com"}]}'

# Send the document (generates tokens and sends emails)
curl -X POST http://localhost:8080/api/documents/<id>/signers/send \
  -H "Authorization: Bearer <token>"
```

---

## Profiles

- **dev** (`application-dev.yml`): points at the dockerized Postgres, uses `ddl-auto: update`, and enables SQL logging.
- **prod** (`application-prod.yml`): uses `ddl-auto: validate` and expects all database values to be supplied via environment variables; missing values cause the app to fail fast.

To run with the production profile:

```bash
export SPRING_PROFILES_ACTIVE=prod
mvn spring-boot:run
```

---

## Useful commands

```bash
# Stop Postgres/pgAdmin
docker compose down

# Stop and remove data volume
docker compose down -v

# Rebuild and run the app
mvn clean spring-boot:run
```

---

## MCP (Model Context Protocol)

SignSage exposes the same `@Tool` methods used internally by `AgentChatService` through an MCP server. This lets MCP clients list documents, check status, find expiring contracts, ask questions, resend invites, and cancel documents.

The server is auto-configured by Spring AI's `spring-ai-starter-mcp-server-webmvc` starter using the **streamable-HTTP** transport.

### Configuration

- **Endpoint:** `POST`/`GET` `http://localhost:8080/mcp`
- **Transport:** Streamable-HTTP (`spring.ai.mcp.server.protocol=STREAMABLE`)
- **Authentication:** Same JWT bearer token as the REST API (`Authorization: Bearer <token>`)
- **Tools provided:** `list_documents`, `get_document_status`, `get_expiring_contracts`, `ask_document`, `resend_invite`, `cancel_document`

The tools are scoped to the authenticated user, and they reuse the existing `SignSageAgentTools` bean. No new tool definitions were added.

### Testing with the MCP Inspector

Install and run the inspector against the local server. The inspector's transport type for streamable HTTP is `http`:

```bash
npx @modelcontextprotocol/inspector \
  --cli http://localhost:8080/mcp \
  --transport http \
  --header "Authorization: Bearer <your-jwt-token>" \
  --method tools/list
```

Replace `<your-jwt-token>` with a token from `POST /api/auth/login`.

Call a tool from the CLI:

```bash
npx @modelcontextprotocol/inspector \
  --cli http://localhost:8080/mcp \
  --transport http \
  --header "Authorization: Bearer <your-jwt-token>" \
  --method tools/call \
  --tool-name list_documents
```

You can also start the web UI and enter the bearer token in the auth panel:

```bash
npx @modelcontextprotocol/inspector
# URL: http://localhost:8080/mcp
# Transport: HTTP (streamable)
# Authorization: Bearer <your-jwt-token>
```

Note: the MCP Inspector requires a current Node version (>=20).

### Known limitations

- Write actions (`resend_invite`, `cancel_document`) execute directly when the tool is called. An MCP client does not currently require a confirmation step before invoking these tools.

---

## Project structure

```
SignSage/
├── pom.xml
├── docker-compose.yml
├── .env.example
├── .gitignore
├── README.md
└── src/
    └── main/
        ├── java/com/signsage/backend/
        │   ├── SignSageBackendApplication.java
        │   ├── config/
        │   │   ├── S3Config.java
        │   │   └── SecurityConfig.java
        │   ├── controller/
        │   │   ├── AuthController.java
        │   │   ├── DocumentController.java
        │   │   ├── HealthCheckController.java
        │   │   └── SignerController.java
        │   ├── dto/
        │   ├── entity/
        │   ├── exception/
        │   ├── repository/
        │   ├── security/
        │   └── service/
        └── resources/
            ├── application.yml
            ├── application-dev.yml
            └── application-prod.yml
```
