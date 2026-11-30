# Many Post — Backend

Spring Boot 3 (Java 21, Maven) backend for **Many Post**, automating Meesho affiliate marketing for **Nexora Collections**.

## Prerequisites

- **Java 21** (JDK 21, e.g., Eclipse Temurin)
- **Maven 3.9+**
- **Docker** & **Docker Compose** (for local PostgreSQL and optional containerized backend)
- **ffmpeg** & **ffprobe** (bundled in `Dockerfile`; install locally if running directly)

## Local Development Setup

### 1. Start PostgreSQL

```bash
docker compose up -d postgres
```

### 2. Generate Credentials & Secrets

Run these commands to generate values for `.env`:

**`ADMIN_PASSWORD_HASH` (BCrypt)**:

```bash
python -c "import bcrypt; print(bcrypt.hashpw(b'your-password', bcrypt.gensalt(12)).decode())"
```

Or using Docker with `httpd`:

```bash
docker run --rm httpd:2.4-alpine htpasswd -nbB admin "your-password" | cut -d: -f2
```

**`JWT_SECRET` (at least 32 bytes)** and **`TOKEN_ENCRYPTION_KEY` (base64 32-byte AES-256 key)**:

```bash
openssl rand -base64 32
```

### 3. Configure Environment Variables

```bash
cp .env.example .env
```

Fill in for local dev:
- `SPRING_PROFILES_ACTIVE=dev`
- `DB_URL=jdbc:postgresql://localhost:5432/manypost`
- `DB_USER=postgres`
- `DB_PASSWORD=postgres`
- `STORAGE_PROVIDER=cloudinary` (default; set to `r2` only if using optional Cloudflare R2)
- `CLOUDINARY_CLOUD_NAME=<your-cloud-name>`
- `CLOUDINARY_API_KEY=<your-api-key>`
- `CLOUDINARY_API_SECRET=<your-api-secret>`
- `ADMIN_USERNAME=admin`
- `ADMIN_PASSWORD_HASH=<bcrypt-hash>`
- `JWT_SECRET=<32+-byte-secret>`
- `TOKEN_ENCRYPTION_KEY=<base64-32-byte-key>`

*(No storage CORS setup is required with Cloudinary direct signed uploads.)*

### 4. Run the Backend

```bash
mvn spring-boot:run
```

Or run the full containerized stack:

```bash
docker compose --profile full up --build
```

The API runs on `http://localhost:8080`. Health check: `GET http://localhost:8080/api/health`.

## Running Tests

```bash
mvn test
```

## Documentation

- [API Contract](docs/API.md)
- [Requirements](docs/REQUIREMENTS.md)
- [Deployment Guide](docs/DEPLOYMENT.md)
- [Platform Accounts Setup](docs/SETUP-ACCOUNTS.md)
