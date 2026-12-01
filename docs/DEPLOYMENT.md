# Many Post — Production Deployment Guide

## Architecture Summary

- **Database**: Supabase PostgreSQL (Flyway runs `V1__init.sql`..`V4__video_needs_review.sql` automatically at startup)
- **Media Storage**: Cloudinary (default signed direct uploads; or optional Cloudflare R2 via `STORAGE_PROVIDER=r2`)
- **Backend**: Spring Boot 3.4.2 + Java 21 + `ffmpeg` container ([Dockerfile](../Dockerfile) / [render.yaml](../render.yaml)) deployed on an always-on host (Render / Railway / VPS)
- **Frontend**: React 18 + Vite dashboard deployed on Vercel ([vercel.json](../../frontend/vercel.json))

---

## 1. Supabase PostgreSQL

1. Create a Supabase project.
2. Copy the **Direct connection** or **Session pooler** JDBC URL (`jdbc:postgresql://<host>:5432/postgres?sslmode=require`) into `DB_URL`, `DB_USER`, and `DB_PASSWORD`.
3. Ensure `flyway` runs on startup cleanly (`hibernate.ddl-auto: validate` is enforced).

---

## 2. Cloudinary Storage

1. Create a Cloudinary account and collect `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET`.
2. Keep `STORAGE_PROVIDER=cloudinary` and `RETENTION_DAYS=2` (raw source videos are automatically purged after retention while product thumbnails in `products/` are kept).

---

## 3. Deploy Backend (`many-post-backend`)

### Option A: Render (`render.yaml`)

1. Push the `backend/` folder as a standalone Git repository.
2. Create a new **Blueprint** or **Docker Web Service** from `render.yaml` / `Dockerfile` on an **always-on** plan (so the IST posting scheduler, 4-hour stats collector, and daily Telegram report run reliably).
3. Configure all secret environment variables from [`.env.example`](../.env.example).
4. Set `GOOGLE_REDIRECT_URI=https://<your-backend-domain>/api/connect/youtube/callback` and add the exact same URI in Google Cloud Console -> OAuth 2.0 Client -> Authorized Redirect URIs.
5. Set `CORS_ALLOWED_ORIGINS=https://nexora-collection.vercel.app` (or your Vercel URL).
6. Health check path: `/api/health` (returns HTTP 200 `{ "status": "UP" }`).

### Option B: Railway / VPS (`Dockerfile`)

```bash
docker build -t many-post-backend .
docker run -d --env-file .env -p 8080:8080 many-post-backend
```

---

## 4. Deploy Frontend (`many-post-frontend`)

1. Push the `frontend/` folder as a standalone Git repository.
2. Import into Vercel with Root Directory `.` (default), Build Command `npm run build`, and Output Directory `dist`.
3. Set `VITE_API_BASE_URL=https://<your-backend-domain>`.
4. Redeploy so the browser client uses the production API URL.

---

## 5. First-Run Checklist

1. Verify `GET https://<your-backend-domain>/api/health` returns `{"status":"UP","database":"UP",...}`.
2. Open the dashboard and sign in with `ADMIN_USERNAME` and the plaintext password matching `ADMIN_PASSWORD_HASH`.
3. Open **Settings**:
   - Confirm schedule (`postsPerDay`, `postTimes` in IST, `reportTime` in IST) and enabled platforms.
   - Verify **Platform Connections** shows `INSTAGRAM` and `FACEBOOK` configured.
   - Click **Connect YouTube** and finish Google OAuth consent.
4. Send `/status` to your Telegram bot (`TELEGRAM_OWNER_CHAT_ID`) to confirm bot polling/webhook communication.
5. When the Nexora store API is ready for catalog sync, set `NEXORA_SYNC_ENABLED=true`, `NEXORA_API_URL`, and `NEXORA_API_KEY`.
