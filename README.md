# PDF Editor Backend

Spring Boot REST API for the React PDF editor. It stores document metadata in
H2 by default (or PostgreSQL/Neon when configured) and PDF files in local
storage.

## Requirements

- Java 21
- Maven 3.9+

## Run

From this directory:

```powershell
mvn spring-boot:run
```

The API listens on `http://localhost:3001/api` by default, matching the
frontend's default API URL. Hibernate creates and updates the H2 schema on
startup; database and PDF files are stored under `.\data`.

Configuration can be overridden with environment variables:

| Variable | Default | Purpose |
| --- | --- | --- |
| `PORT` | `3001` | HTTP port |
| `PDF_DATA_DIR` | `.\data\documents` | PDF file storage directory |
| `DATABASE_URL` | unset | PostgreSQL URI; set this to use Neon instead of the local H2 database |
| `SPRING_DATASOURCE_URL` | local H2 URL | Alternative JDBC URL when not using `DATABASE_URL` |
| `FRONTEND_ORIGIN` | `http://localhost:5173` | Allowed browser origin |
| `PDF_SECURITY_ENABLED` | `false` | Require JWTs for document and PDF routes |
| `JWT_SECRET` | generated for this process | Base64-encoded key of at least 32 bytes; required when security is enabled |
| `PDF_ADMIN_USERNAME` | unset | Bootstrap administrator username |
| `PDF_ADMIN_EMAIL` | unset | Bootstrap administrator email |
| `PDF_ADMIN_PASSWORD` | unset | Bootstrap administrator password (12–72 characters) |

For a persistent deployment, use `docker compose up --build`; the compose
configuration mounts `.\data` for the database and uploaded PDFs. Set
`PDF_SECURITY_ENABLED=true` and provide a strong, unique `JWT_SECRET` before exposing the API. Account registration is public and all
new accounts have the `USER` role. Set all three `PDF_ADMIN_*` variables to
create the initial `ADMIN` account safely at startup.

To use Neon with Docker Compose, put the full PostgreSQL URI in a local
`.env` file as `DATABASE_URL=...`; do not commit that file. The backend converts
the PostgreSQL URI to JDBC and enforces TLS. Alternatively, configure
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and
`SPRING_DATASOURCE_PASSWORD`. Keep the connection string and password out of
source control and logs.

## Swagger UI

When the backend is running, open
`http://localhost:3001/swagger-ui/index.html`. The OpenAPI JSON is available at
`http://localhost:3001/v3/api-docs`. Swagger UI is also exposed when JWT
protection is enabled; use its **Authorize** button with a bearer access token
for protected operations.

## Deploy to Render

This repository includes a Render Blueprint in `render.yaml`. It deploys the
Docker image as a web service, uses `/api/health` for health checks, and
attaches a persistent disk at `/app/data` for uploaded PDFs. The Starter plan
is used because Render persistent disks are not available on the free web
service plan.

1. Rotate the Neon database password that was shared in chat. Push this
   repository to GitHub, then in Render choose **New → Blueprint** and connect
   the repository containing `render.yaml`.
2. Provide the Blueprint's secret values in Render: `DATABASE_URL` (the
   rotated Neon URI), `JWT_SECRET` (Base64 for at least 32 random bytes),
   `PDF_ADMIN_USERNAME`, `PDF_ADMIN_EMAIL`, `PDF_ADMIN_PASSWORD`, and
   `FRONTEND_ORIGIN` (the deployed frontend's exact origin, without a path).
3. Apply the Blueprint. Render builds the Docker image and provides `PORT`
   automatically. Keep the disk mount and `PDF_DATA_DIR=/app/data/documents`
   unchanged so PDF uploads survive restarts and redeploys.
4. Verify `/api/health` and `/swagger-ui/index.html` on the generated
   `onrender.com` service URL.
5. In the frontend hosting settings, set `VITE_API_BASE` to
   `https://<your-render-service>.onrender.com/api`, then rebuild and redeploy
   the frontend.

The Blueprint enables JWT enforcement. The current React frontend does not
send bearer tokens, so add its login/token handling before using protected
document and PDF routes from that frontend. Do not put Neon credentials or JWT
secrets in frontend variables.

## API

### Documents

- `GET /documents?includeTrash=true`
- `POST /documents/upload` — multipart field `files`, up to 20 PDFs
- `GET /documents/{id}`
- `PATCH /documents/{id}` — update `name`, `favorite`, `trashed`, or `pages`
- `DELETE /documents/{id}`
- `GET /documents/{id}/file`
- `GET /documents/{id}/download`
- `PUT /documents/{id}/file` — multipart field `file`; optional `clearAnnotations` and `pages`
- `GET /documents/{id}/versions`
- `POST /documents/{id}/versions/{versionId}/restore`

PDF uploads must have a `.pdf` extension, a valid PDF header and parse as a
PDF. Individual uploads are limited to 100 MB.

### Annotations

- `GET /documents/{id}/annotations`
- `PUT /documents/{id}/annotations` — `{ "annotations": [...] }` (up to 500)
- `POST /documents/{id}/annotations`
- `PUT /documents/{id}/annotations/{annotationId}`
- `DELETE /documents/{id}/annotations/{annotationId}`

The collection `PUT` route is included for compatibility with the current
React editor. Annotation objects are preserved as submitted.

### PDF operations

- `POST /pdf/merge` — multipart `files` (2–20 PDFs)
- `POST /pdf/split` — multipart `file` and `pages` (for example `1,3-5`)
- `POST /pdf/rotate` — multipart `file`, optional `pages`, and `degrees`
- `POST /pdf/export` — multipart `file` and optional JSON `annotations`

PDF operation responses are downloadable `application/pdf` files.

### Authentication

- `POST /auth/register` — JSON `username`, `email`, and `password` (8–72 characters)
- `POST /auth/login` — JSON `username` and `password`
- `POST /auth/refresh` — JSON `refreshToken`; rotates the refresh token
- `POST /auth/logout` — JSON `refreshToken`; revokes it

Access tokens are signed JWTs with a 15-minute lifetime. Refresh tokens expire
after 30 days and are stored as SHA-256 hashes. JWT enforcement is opt-in so
the current React frontend remains usable as-is; when enabled, send
`Authorization: Bearer <accessToken>`. Requests under `/admin` require the
`ADMIN` role.

## Test

```powershell
mvn test
```
