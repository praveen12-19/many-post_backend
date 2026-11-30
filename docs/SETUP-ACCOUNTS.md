# Many Post — Platform Account Setup

## 1. Media Storage: Cloudinary (Default)

1. Sign up for a free account at [cloudinary.com](https://cloudinary.com).
2. From the **Programmable Media → Dashboard**, copy:
   - **Cloud Name** → `CLOUDINARY_CLOUD_NAME`
   - **API Key** → `CLOUDINARY_API_KEY`
   - **API Secret** → `CLOUDINARY_API_SECRET`
3. Set `STORAGE_PROVIDER=cloudinary` in `backend/.env` (this is the default).
4. **No browser CORS configuration is needed:** the frontend uses signed multipart `POST` uploads directly to `https://api.cloudinary.com/v1_1/<cloudName>/video/upload`.
5. **Free plan limits & folder layout:**
   - Max video size: **100 MB** (`videos/` folder, deleted `RETENTION_DAYS` after `POSTED` with `invalidate=true`)
   - Max image size: **10 MB** (`products/` folder for chosen product images, never deleted; `tmp/` for temporary frames, cleaned after 1 day)
   - Public video URLs are plain `.mp4` `secure_url` values with **no transformations** (avoiding transformation credit usage and the 40 MB transformed-video cap).

### Optional Alternative: Cloudflare R2 (`STORAGE_PROVIDER=r2`)
Only needed if you switch `STORAGE_PROVIDER=r2`:
- Provide `R2_ACCOUNT_ID`, `R2_ACCESS_KEY`, `R2_SECRET_KEY`, `R2_BUCKET`, and `R2_PUBLIC_BASE_URL`.
- Configure a bucket CORS policy on R2 allowing `PUT` from your frontend origin.

---

## 2. Other Integrations

Detailed manual account and OAuth setup steps for Meta (Instagram Graph API & Facebook Pages API), YouTube Data/Analytics API, Telegram Bot API, and Google Gemini API will be expanded in Phases 3–8.
