# SignSage API Reference

Base URL: `http://localhost:8080/api`

All authenticated endpoints require an `Authorization` header with a Bearer JWT obtained from `POST /api/auth/login`.

---

## Authentication

### `POST /api/auth/register`

Create a new user account.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "name": "Ada Lovelace",
    "email": "ada@example.com",
    "password": "password123"
  }'
```

**Response:** `201 Created`

```json
{
  "id": 1,
  "name": "Ada Lovelace",
  "email": "ada@example.com",
  "createdAt": "2026-07-24T17:00:00"
}
```

---

### `POST /api/auth/login`

Authenticate and receive a JWT.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "ada@example.com",
    "password": "password123"
  }'
```

**Response:** `200 OK`

```json
{
  "token": "eyJhbGciOiJIUzUxMiJ9..."
}
```

---

### `GET /api/auth/me`

Get the currently authenticated user's profile.

**Request:**

```bash
curl -s http://localhost:8080/api/auth/me \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "id": 1,
  "name": "Ada Lovelace",
  "email": "ada@example.com",
  "createdAt": "2026-07-24T17:00:00"
}
```

---

## Health

### `GET /api/health`

Basic liveness check.

**Request:**

```bash
curl -s http://localhost:8080/api/health
```

**Response:** `200 OK`

```json
{
  "status": "UP"
}
```

---

### `GET /api/health/db`

Database connectivity check.

**Request:**

```bash
curl -s http://localhost:8080/api/health/db
```

**Response:** `200 OK` (or `503` if DB is unreachable)

```json
{
  "status": "UP",
  "database": "UP"
}
```

---

## Documents

All document endpoints require authentication.

Documents may be in one of the following statuses: `DRAFT`, `SENT`, `PARTIALLY_SIGNED`, `COMPLETED`, `DECLINED`, `CANCELLED`, `CHANGES_REQUESTED`, or `SUPERSEDED`.

### `POST /api/documents`

Upload a PDF document.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/documents \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@/path/to/document.pdf" \
  -F "title=Contract"
```

**Response:** `201 Created`

```json
{
  "id": 2,
  "title": "Contract",
  "originalFilename": "document.pdf",
  "contentType": "application/pdf",
  "fileSize": 12345,
  "status": "DRAFT",
  "createdAt": "2026-07-24T17:05:00"
}
```

---

### `GET /api/documents`

List all documents for the authenticated user.

**Request:**

```bash
curl -s http://localhost:8080/api/documents \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
[
  {
    "id": 1,
    "title": "Contract",
    "originalFilename": "document.pdf",
    "contentType": "application/pdf",
    "fileSize": 12345,
    "status": "DRAFT",
    "createdAt": "2026-07-24T17:05:00"
  }
]
```

---

### `GET /api/documents/stats`

Get dashboard statistics for the authenticated user, scoped to their own documents.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/stats \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "totalDocuments": 12,
  "byStatus": {
    "DRAFT": 2,
    "SENT": 3,
    "PARTIALLY_SIGNED": 0,
    "COMPLETED": 5,
    "DECLINED": 1,
    "CANCELLED": 0,
    "CHANGES_REQUESTED": 1,
    "SUPERSEDED": 2
  },
  "completedOverTime": [
    { "date": "2026-07-01", "count": 1 },
    { "date": "2026-07-02", "count": 0 }
  ],
  "signerStats": {
    "totalInvited": 20,
    "signed": 14,
    "pending": 4,
    "declined": 1,
    "changesRequested": 1
  }
}
```

- `byStatus` — counts of the current user's documents grouped by status.
- `completedOverTime` — one entry per day for the last 30 days (oldest to newest), counting documents that reached `COMPLETED` status on that day.
- `signerStats` — counts of all signers across the user's documents, grouped by signer status.

---

### `GET /api/documents/{id}`

Get a single document's metadata.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/1 \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "id": 1,
  "title": "Contract",
  "originalFilename": "document.pdf",
  "contentType": "application/pdf",
  "fileSize": 12345,
  "status": "DRAFT",
  "createdAt": "2026-07-24T17:05:00"
}
```

---

### `GET /api/documents/{id}/file`

Generate a temporary presigned S3 URL to download the file.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/1/file \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "url": "https://sign-sage-s3.s3.us-east-2.amazonaws.com/1/...?X-Amz-..."
}
```

---

### `DELETE /api/documents/{id}`

Delete a document and its S3 object.

**Request:**

```bash
curl -s -X DELETE http://localhost:8080/api/documents/1 \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `204 No Content` (empty body)

---

### `POST /api/documents/{id}/cancel`

Cancel a document that has been sent but not yet completed or declined. Only allowed while the document status is `SENT`. Pending signers are emailed that the document has been cancelled (or logged in mock mode). Once cancelled, all signing tokens return `410`.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/documents/1/cancel \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "id": 1,
  "title": "Contract",
  "originalFilename": "document.pdf",
  "contentType": "application/pdf",
  "fileSize": 12345,
  "status": "CANCELLED",
  "createdAt": "2026-07-24T17:05:00"
}
```

**Errors:**
- `400` — Document is not in `SENT` status.
- `403` — Requester does not own the document.
- `404` — Document not found.

---

### `POST /api/documents/{id}/revise`

Create a new version of a document while it is in `CHANGES_REQUESTED` status. The revised PDF is uploaded to S3, a new `Document` row is created as a linked version, and all signers from the original are copied to the new version as fresh `PENDING` signers. The original document is moved to `SUPERSEDED`. Owner only.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/documents/8/revise \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@/path/to/revised.pdf" \
  -F "title=Revised Contract"
```

**Response:** `201 Created`

```json
{
  "id": 9,
  "title": "Revised Contract",
  "status": "DRAFT",
  "versionNumber": 2,
  "originalDocumentId": 8,
  "createdAt": "2026-07-28T18:00:00"
}
```

**Errors:**
- `400` — Document is not in `CHANGES_REQUESTED` status, the file is missing, or the file is not a PDF.
- `403` — Requester does not own the document.
- `404` — Document not found.
- `500` — S3 upload failure.

---

### `GET /api/documents/{id}/versions`

List every version of a document, starting from the root version and including all linked revisions. Ordered by `versionNumber` ascending. Owner only.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/8/versions \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
[
  {
    "id": 8,
    "title": "Contract",
    "status": "SUPERSEDED",
    "versionNumber": 1,
    "originalDocumentId": null,
    "createdAt": "2026-07-28T17:00:00"
  },
  {
    "id": 9,
    "title": "Revised Contract",
    "status": "DRAFT",
    "versionNumber": 2,
    "originalDocumentId": 8,
    "createdAt": "2026-07-28T18:00:00"
  }
]
```

**Errors:**
- `403` — Requester does not own the document.
- `404` — Document not found.

---

### `GET /api/documents/{id}/comparison`

Compare a revised document with the version immediately before it in the version chain. Owner only. The result is cached on first generation and returned from the cache afterward. Useful before re-sending a revised document.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/11/comparison \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "hasPreviousVersion": true,
  "previousVersionNumber": 2,
  "currentVersionNumber": 3,
  "added": [
    {
      "pageReference": "Page 1",
      "description": "Added a governing law clause."
    }
  ],
  "removed": [],
  "modified": [
    {
      "pageReference": "Page 2",
      "description": "Payment term changed from Net 15 to Net 30."
    }
  ]
}
```

If the document is the first version in its chain:

```json
{
  "hasPreviousVersion": false,
  "previousVersionNumber": null,
  "currentVersionNumber": 1,
  "added": [],
  "removed": [],
  "modified": []
}
```

**Errors:**
- `403` — Requester does not own the document.
- `404` — Document not found.

---

### `GET /api/documents/{id}/review`

Generate an AI-powered risk assessment for the contract. Owner only. The document must be indexed first. The result is cached on first generation and returned from the cache afterward.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/11/review \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "riskScore": 62,
  "issues": [
    {
      "severity": "HIGH",
      "title": "Unlimited liability",
      "description": "The contract states the vendor is liable for all damages without a monetary cap, which exposes the business to unpredictable losses.",
      "pageReference": "Page 2"
    },
    {
      "severity": "MEDIUM",
      "title": "Auto-renewal",
      "description": "The agreement automatically renews for successive one-year terms unless notice is given 90 days in advance.",
      "pageReference": "Page 4"
    },
    {
      "severity": "LOW",
      "title": "Missing termination clause",
      "description": "No explicit termination-for-convenience clause was found in the document.",
      "pageReference": "General"
    }
  ],
  "recommendations": [
    "Negotiate a liability cap tied to annual fees paid.",
    "Shorten the auto-renewal notice window or remove auto-renewal.",
    "Add a termination-for-convenience clause with reasonable notice."
  ]
}
```

**Errors:**
- `400` — Document has not been indexed yet.
- `403` — Requester does not own the document.
- `404` — Document not found.

---

### `GET /api/documents/{id}/audit`

Retrieve the audit trail for a document. Owner only.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/1/audit \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
[
  {
    "id": 1,
    "action": "UPLOADED",
    "actor": "ada@example.com",
    "metadata": null,
    "timestamp": "2026-07-24T17:05:00"
  },
  {
    "id": 2,
    "action": "SENT",
    "actor": "ada@example.com",
    "metadata": null,
    "timestamp": "2026-07-24T17:10:00"
  },
  {
    "id": 3,
    "action": "VIEWED",
    "actor": "Bob (bob@example.com)",
    "metadata": "2",
    "timestamp": "2026-07-24T17:15:00"
  }
]
```

**Errors:**
- `403` — Requester does not own the document.
- `404` — Document not found.

---

## Signers

Signer endpoints are nested under `/api/documents/{documentId}/signers`.

### `POST /api/documents/{documentId}/signers`

Add one or more signers to a document.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/documents/1/signers \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "signers": [
      { "name": "Bob", "email": "bob@example.com" }
    ]
  }'
```

**Response:** `201 Created`

```json
[
  {
    "id": 2,
    "name": "Bob",
    "email": "bob@example.com",
    "status": "PENDING",
    "signingToken": null,
    "createdAt": "2026-07-24T17:10:00",
    "changeComment": null,
    "changeRequestedAt": null
  }
]
```

---

### `GET /api/documents/{documentId}/signers`

List all signers for a document.

**Request:**

```bash
curl -s http://localhost:8080/api/documents/1/signers \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
[
  {
    "id": 2,
    "name": "Bob",
    "email": "bob@example.com",
    "status": "PENDING",
    "signingToken": null,
    "createdAt": "2026-07-24T17:10:00",
    "changeComment": null,
    "changeRequestedAt": null
  }
]
```

---

### `DELETE /api/documents/{documentId}/signers/{signerId}`

Remove a signer from a document.

**Request:**

```bash
curl -s -X DELETE http://localhost:8080/api/documents/1/signers/2 \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `204 No Content` (empty body)

---

### `POST /api/documents/{documentId}/signers/send`

Send the document to all signers, generating unique signing tokens and sending invitation emails.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/documents/1/signers/send \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
[
  {
    "id": 2,
    "name": "Bob",
    "email": "bob@example.com",
    "status": "PENDING",
    "signingToken": "de8e6010-76f8-4594-be50-c174d8a2bfe7",
    "createdAt": "2026-07-24T17:10:00",
    "changeComment": null,
    "changeRequestedAt": null
  }
]
```

> When `MAIL_MOCK_MODE=true`, invitation emails are logged to the console instead of being sent via SMTP.

---

### `POST /api/documents/{documentId}/signers/{signerId}/resend`

Resend the signing invitation to a specific signer. Only allowed while the document is `SENT` and the signer is still `PENDING`. Reuses the signer's existing `signingToken`.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/documents/1/signers/2/resend \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "id": 2,
  "name": "Bob",
  "email": "bob@example.com",
  "status": "PENDING",
  "signingToken": "de8e6010-76f8-4594-be50-c174d8a2bfe7",
  "createdAt": "2026-07-24T17:10:00",
  "changeComment": null,
  "changeRequestedAt": null
}
```

**Errors:**
- `400` — Document is not `SENT` or signer is not `PENDING`.
- `403` — Requester does not own the document.
- `404` — Document or signer not found.

---

## Audit Log

Audit entries track important lifecycle events for a document. They are returned by `GET /api/documents/{id}/audit` and are created automatically by upload, send, view, sign, decline, finalize, resend, and cancel operations.

### `AuditLogResponse`

| Field | Type | Description |
|-------|------|-------------|
| `id` | Long | Audit entry ID |
| `action` | String | One of `UPLOADED`, `SENT`, `VIEWED`, `SIGNED`, `DECLINED`, `CHANGES_REQUESTED`, `RESENT`, `CANCELLED`, `COMPLETED`, `REVISED` |
| `actor` | String | Owner email for owner actions, or signer name/email for signer actions |
| `metadata` | String | Optional extra context, e.g. the signer ID for `VIEWED`/`SIGNED`/`DECLINED`/`RESENT` |
| `timestamp` | ISO 8601 | When the action was recorded |

---

## Public Signing

These endpoints are **public** and do **not** require a JWT. The signing token from `POST /api/documents/{documentId}/signers/send` is used directly in the URL.

### `GET /api/sign/{token}`

Retrieve the signing session for a signer. Validates that the token exists, the signer is still `PENDING`, and the parent document is `SENT`.

**Request:**

```bash
curl -s http://localhost:8080/api/sign/de8e6010-76f8-4594-be50-c174d8a2bfe7
```

**Response:** `200 OK`

```json
{
  "documentTitle": "Contract",
  "presignedUrl": "https://sign-sage-s3.s3.us-east-2.amazonaws.com/1/...?X-Amz-...",
  "signerName": "Bob"
}
```

**Errors:**
- `404` — Invalid signing token.
- `410` — Token already used or the document is no longer in `SENT` status.

---

### `POST /api/sign/{token}`

Submit a signature for a signer. The `signatureImage` should be a base64-encoded PNG (optionally prefixed with `data:image/png;base64,`). When all signers have signed, the document is automatically finalized: a final PDF is generated and uploaded to S3, the document status becomes `COMPLETED`, and completion emails are sent (or logged in mock mode).

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/sign/de8e6010-76f8-4594-be50-c174d8a2bfe7 \
  -H "Content-Type: application/json" \
  -d '{
    "signatureImage": "data:image/png;base64,iVBORw0KGgo..."
  }'
```

**Response:** `200 OK`

```json
{
  "id": 2,
  "name": "Bob",
  "email": "bob@example.com",
  "status": "SIGNED",
  "signingToken": "de8e6010-76f8-4594-be50-c174d8a2bfe7",
  "createdAt": "2026-07-24T17:10:00",
  "changeComment": null,
  "changeRequestedAt": null
}
```

**Errors:**
- `400` — `signatureImage` is required.
- `404` — Invalid signing token.
- `410` — Token already used or document not in `SENT` status.
- `500` — Failed to generate or upload the final PDF.

---

### `POST /api/sign/{token}/decline`

Decline to sign a document. Sets the signer to `DECLINED`, sets the parent document to `DECLINED`, and emails the document owner (or logs in mock mode). The optional `reason` is included in the decline email.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/sign/de8e6010-76f8-4594-be50-c174d8a2bfe7/decline \
  -H "Content-Type: application/json" \
  -d '{
    "reason": "I do not agree to the terms"
  }'
```

**Response:** `200 OK`

```json
{
  "id": 2,
  "name": "Bob",
  "email": "bob@example.com",
  "status": "DECLINED",
  "signingToken": "de8e6010-76f8-4594-be50-c174d8a2bfe7",
  "createdAt": "2026-07-24T17:10:00",
  "changeComment": null,
  "changeRequestedAt": null
}
```

**Errors:**
- `404` — Invalid signing token.
- `410` — Token already used or document not in `SENT` status.

---

### `POST /api/sign/{token}/request-changes`

Request changes to a document before signing. Sets the signer to `CHANGES_REQUESTED`, sets the parent document to `CHANGES_REQUESTED`, saves the `comment`, and emails the document owner (or logs in mock mode). The `comment` is required and cannot be blank.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/sign/de8e6010-76f8-4594-be50-c174d8a2bfe7/request-changes \
  -H "Content-Type: application/json" \
  -d '{
    "comment": "Please increase the payment term to Net 30."
  }'
```

**Response:** `200 OK`

```json
{
  "id": 2,
  "name": "Bob",
  "email": "bob@example.com",
  "status": "CHANGES_REQUESTED",
  "signingToken": "de8e6010-76f8-4594-be50-c174d8a2bfe7",
  "createdAt": "2026-07-24T17:10:00",
  "changeComment": "Please increase the payment term to Net 30.",
  "changeRequestedAt": "2026-07-24T17:15:00"
}
```

**Errors:**
- `400` — `comment` is required and cannot be blank.
- `404` — Invalid signing token.
- `410` — Token already used or document not in `SENT` status.

---

### `GET /api/sign/{token}/comparison`

Public endpoint for a signer to compare the current document with the immediately preceding version in its revision chain. The signing token must be pending and the document must be in `SENT` status. The result is cached on first generation.

**Request:**

```bash
curl -s http://localhost:8080/api/sign/de8e6010-76f8-4594-be50-c174d8a2bfe7/comparison
```

**Response:** `200 OK`

```json
{
  "hasPreviousVersion": true,
  "previousVersionNumber": 2,
  "currentVersionNumber": 3,
  "added": [
    {
      "pageReference": "Page 1",
      "description": "Added a governing law clause."
    }
  ],
  "removed": [],
  "modified": [
    {
      "pageReference": "Page 2",
      "description": "Payment term changed from Net 15 to Net 30."
    }
  ]
}
```

**Errors:**
- `404` — Invalid signing token.
- `410` — Token already used or document not in `SENT` status.

---

## Agent

The agent exposes a conversational assistant that can invoke tools on the user's behalf to list documents, check status, find expiring contracts, ask questions, resend invites, and cancel documents.

All agent endpoints require authentication.

### `POST /api/agent/chat`

Send a natural-language message to the agent. The model decides which tools to call, in what order, to answer the message or carry out the request.

**Request:**

```bash
curl -s http://localhost:8080/api/agent/chat \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"message": "Which of my documents are expiring in the next 30 days?"}'
```

**Response:** `200 OK`

```json
{
  "response": "You have one document expiring soon: 'Service Agreement 2025' expires on 2025-08-15.",
  "toolsUsed": [
    "get_expiring_contracts"
  ]
}
```

The `toolsUsed` array lists the tools that were actually invoked to produce the response. The model may chain multiple tool calls for a single user message, for example:

```json
{
  "response": "I found your 'Service Agreement 2025' and resent the invite to Bob (bob@example.com).",
  "toolsUsed": [
    "list_documents",
    "resend_invite"
  ]
}
```

**Errors:**
- `401` — Missing or invalid JWT.
- `500` — Agent failed to generate a response.

### `GET /api/agent/messages`

Returns the current user's agent conversation history, ordered oldest to newest. The most recent 20 messages are used as context for new `/api/agent/chat` requests.

**Request:**

```bash
curl -s http://localhost:8080/api/agent/messages \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
[
  {
    "id": 1,
    "role": "USER",
    "content": "List my documents",
    "toolsInvoked": [],
    "createdAt": "2026-07-29T18:30:00"
  },
  {
    "id": 2,
    "role": "ASSISTANT",
    "content": "Here are your documents: ...",
    "toolsInvoked": ["list_documents"],
    "createdAt": "2026-07-29T18:30:05"
  }
]
```

**Errors:**
- `401` — Missing or invalid JWT.

### `DELETE /api/agent/messages`

Clears the current user's agent conversation history.

**Request:**

```bash
curl -s -X DELETE http://localhost:8080/api/agent/messages \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `204 No Content`

**Errors:**
- `401` — Missing or invalid JWT.

---

## Dev Seeding (dev-only)

> **⚠️ WARNING: These endpoints are intended for local development and demos only. They create and destroy synthetic data, including documents, signers, S3 objects, and vector embeddings. Do NOT enable `ENABLE_DEV_SEEDING` in any real or production environment.**

These endpoints are gated by the `ENABLE_DEV_SEEDING` environment variable. When that variable is not `true`, the routes are unregistered and the server returns `404` as if they did not exist.

### `POST /api/dev/seed`

Generates ~25-30 synthetic `Document` and `Signer` rows for the authenticated user, uploads 5 sample PDFs to S3, and creates realistic demo data with a believable mix of statuses and timestamps spread across the last 60 days.

For 2-3 featured documents, it also runs the real indexing, AI contract review, and version-comparison pipelines so those documents have genuine AI-generated risk scores, citations, and change summaries.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/dev/seed \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `200 OK`

```json
{
  "seededDocuments": 30
}
```

**Errors:**
- `401` — Missing or invalid JWT.
- `404` — Endpoint is disabled (default if `ENABLE_DEV_SEEDING` is not `true`).

### `POST /api/dev/seed/clear`

Deletes all data previously seeded by `POST /api/dev/seed` for the authenticated user, including related S3 objects, vector embeddings, and audit logs.

**Request:**

```bash
curl -s -X POST http://localhost:8080/api/dev/seed/clear \
  -H "Authorization: Bearer $TOKEN"
```

**Response:** `204 No Content`

**Errors:**
- `401` — Missing or invalid JWT.
- `404` — Endpoint is disabled.

---

## Common Status Codes

| Code | Meaning |
|------|---------|
| `200` | OK |
| `201` | Created |
| `204` | No Content |
| `400` | Bad Request (validation error or invalid file type) |
| `401` | Unauthorized (missing or invalid JWT) |
| `403` | Forbidden (not the document owner) |
| `404` | Not Found |
| `410` | Gone (signing token already used or document unavailable) |
| `500` | Internal Server Error (e.g., S3 upload failure) |
