# Many Post — Deployment Guide

Deployment instructions will be finalized in Phase 8. High-level target architecture:

1. **Database**: PostgreSQL on Supabase (use direct connection or session pooler URL for `DB_URL` so Flyway migrations succeed).
2. **Object Storage (Cloudinary default)**: Configure `STORAGE_PROVIDER=cloudinary`, `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET`. No CORS configuration is required for Cloudinary direct uploads. *(Only if you opt into `STORAGE_PROVIDER=r2` do you need `R2_*` env vars and an R2 CORS rule.)*
3. **Backend (`many-post-backend`)**: Always-on container host (Railway, Render paid, or VPS) building `Dockerfile` at the backend repo root. Set all environment variables from `.env.example`.
4. **Telegram**: Verify bot connectivity (`polling` mode requires no public URL; `webhook` mode requires HTTPS + secret token).
5. **Frontend (`many-post-frontend`)**: Vercel connected to the frontend repository with Root Directory `.` (default), build command `npm run build`, output directory `dist`, and `VITE_API_BASE_URL` pointing to the backend URL.
