# Many Post — REST API Contract

All timestamps are stored and serialized in UTC (ISO-8601). Scheduling and reporting operate in `Asia/Kolkata` (IST).

## Authentication

All `/api/**` endpoints except `POST /api/auth/login` and `GET /api/health` require:

```
Authorization: Bearer <jwt>
```

### `POST /api/auth/login` (Public)

Request:
```json
{
  "username": "admin",
  "password": "secret"
}
```

Response `200 OK`:
```json
{
  "token": "<jwt>",
  "expiresAt": "2026-11-29T12:00:00Z",
  "username": "admin"
}
```

Rate-limited per client IP on repeated failed attempts (`429 Too Many Requests`).

---

## Health

### `GET /api/health` (Public)

Checks application and database connectivity.

Response `200 OK`:
```json
{
  "status": "UP",
  "database": "UP",
  "timestamp": "2026-11-29T07:00:00Z"
}
```

Response `503 Service Unavailable` if database check fails.

---

## Error Format

All errors return a consistent JSON body:

```json
{
  "timestamp": "2026-11-29T07:00:00Z",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "Invalid settings request",
  "details": {
    "postTimes": "Number of post times must equal postsPerDay"
  }
}
```

---

## Shared Enums

- **VideoStatus**: `UPLOADED`, `PROCESSING`, `DRAFT`, `APPROVED`, `POSTING`, `POSTED`, `PARTIAL`, `SKIPPED`, `REJECTED`, `FAILED`
- **Platform**: `INSTAGRAM`, `YOUTUBE`, `FACEBOOK`
- **PostStatus**: `PENDING`, `PUBLISHED`, `FAILED`
- **CaptionLanguage**: `en`, `ta`, `en-ta`

---

## Settings

### `GET /api/settings`

Response `200 OK`:
```json
{
  "postsPerDay": 1,
  "postTimes": ["19:00"],
  "todayOverride": null,
  "todayOverrideDate": null,
  "paused": false,
  "brandHandle": "@meesho",
  "captionLanguage": "en",
  "categories": ["Kurtis", "Sarees", "Footwear"],
  "genders": ["Women", "Men", "Kids", "Unisex"],
  "imageSecond": 2.0,
  "autoPublish": false,
  "platformsEnabled": ["INSTAGRAM", "YOUTUBE", "FACEBOOK"],
  "reportTime": "21:30",
  "lowQueueThreshold": 2
}
```

### `PUT /api/settings`

Validation rules:
- `postsPerDay`: integer 1..6
- `postTimes`: non-empty list of `"HH:mm"` strings; length must equal `postsPerDay`; times must be at least 90 minutes apart
- `captionLanguage`: `en`, `ta`, or `en-ta`
- `imageSecond`: >= 0.0
- `platformsEnabled`: subset of `INSTAGRAM`, `YOUTUBE`, `FACEBOOK`
- `reportTime`: `"HH:mm"`
- `lowQueueThreshold`: >= 0

Request & Response: same shape as `GET /api/settings` (excluding server-managed `todayOverride`/`todayOverrideDate` on input).

### `POST /api/settings/pause`

Sets `paused = true`. Returns updated settings.

### `POST /api/settings/resume`

Sets `paused = false`. Returns updated settings.

---

## Videos (Upload & Registration)

### `POST /api/videos/upload-signature`

Generates direct-upload parameters for the active storage provider (`cloudinary` by default, or optional `r2`). Never exposes `CLOUDINARY_API_SECRET`.

Free plan limits enforced: max video `100 MB`, max image `10 MB` (when images are uploaded to `products/`).

Request:
```json
{
  "fileName": "kurti.mp4",
  "contentType": "video/mp4",
  "fileSizeBytes": 15728640
}
```

Response `200 OK` (Cloudinary):
```json
{
  "provider": "cloudinary",
  "cloudName": "<cloud-name>",
  "apiKey": "<api-key>",
  "timestamp": 1732968000,
  "signature": "<hmac-sha1-signature>",
  "folder": "videos",
  "publicId": "<uuid>",
  "uploadUrl": "https://api.cloudinary.com/v1_1/<cloud-name>/video/upload"
}
```

Frontend then sends `multipart/form-data` (`file`, `api_key`, `timestamp`, `signature`, `folder`, `public_id`) directly to `uploadUrl`.

### `POST /api/videos`

Registers the uploaded video in status `UPLOADED`. Stores Cloudinary `public_id` in `storageKey` and plain `secure_url` (no transformations) in `publicUrl`.

Request:
```json
{
  "storageKey": "videos/<uuid>",
  "publicUrl": "https://res.cloudinary.com/<cloud-name>/video/upload/v123/videos/<uuid>.mp4",
  "affiliateLink": "https://www.meesho.com/...",
  "note": "Optional AI hint",
  "fileSizeBytes": 15728640
}
```

Response `201 Created`:
```json
{
  "id": "uuid",
  "storageKey": "videos/<uuid>",
  "publicUrl": "https://res.cloudinary.com/<cloud-name>/video/upload/v123/videos/<uuid>.mp4",
  "affiliateLink": "https://www.meesho.com/...",
  "note": "Optional AI hint",
  "productName": null,
  "category": null,
  "gender": null,
  "description": null,
  "imageKey": null,
  "imageUrl": null,
  "imageSecond": 2.0,
  "durationSec": null,
  "status": "UPLOADED",
  "queuePosition": null,
  "createdAt": "2026-11-30T12:00:00Z",
  "approvedAt": null,
  "postedAt": null
}
```

### `GET /api/videos?status=&page=0&size=20`

Lists videos ordered by `createdAt` descending. Optional `status` filter (`VideoStatus`).

Response `200 OK`:
```json
{
  "items": [ ... ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

### `GET /api/videos/{id}`

Returns a single `VideoResponse`.

### `GET /api/videos/{id}/analytics`

Returns analytical status and metrics (`views`, `likes`, `comments`, `shares`, `saves`, `subscribersGained`, and time-series `history`) across all 3 platforms (`YOUTUBE`, `INSTAGRAM`, `FACEBOOK`) for the specified video.

### `POST /api/videos/{id}/skip`

Marks an `APPROVED` queued video as `SKIPPED`, clears its `queuePosition`, and compacts remaining queue positions.

### `PUT /api/queue/order`

Reorders all `APPROVED` queued videos. Request body:
```json
{
  "orderedIds": ["uuid-1", "uuid-2"]
}
```
Returns the reordered `VideoResponse[]`.

### `PUT /api/videos/{id}`

Updates editable draft fields (`productName`, `category`, `gender`, `description`, `affiliateLink`, `note`, `imageSecond`) on a `DRAFT` video.

### `POST /api/videos/{id}/approve`

Optional body `{ "imageSecond": 2.0 }`. Promotes the selected thumbnail to `products/`, cleans up `tmp/` frames, assigns `queuePosition`, and sets status to `APPROVED`.

### `POST /api/videos/{id}/reject`

Marks a `DRAFT` or `FAILED` video as `REJECTED` and deletes its stored video and temporary frames.

### `POST /api/videos/{id}/regenerate`

Re-runs AI product detail extraction on a `DRAFT` or `FAILED` video.

### `DELETE /api/videos/{id}`

Deletes the video from storage (if not yet deleted) and removes the record (`204 No Content`).

---

## Telegram Bot & Webhook (Phase 4)

### `POST /api/telegram/webhook`

Receives Telegram Bot API `Update` JSON payloads when `TELEGRAM_MODE=webhook`.

- Header (optional unless `TELEGRAM_WEBHOOK_SECRET` is configured): `X-Telegram-Bot-Api-Secret-Token`
- Security: validates secret token in constant time (returns `403 Forbidden` on mismatch) and ignores any message or callback query whose `chat.id` does not match `TELEGRAM_OWNER_CHAT_ID`.
- Supported owner commands: `/start`, `/help`, `/posts N`, `/times HH:MM ...`, `/today N`, `/queue`, `/pause`, `/resume`, `/skip`, `/postnow`, `/report`, `/brand @handle`, `/status`.
- Supported draft inline button callbacks: `draft:img:{1|2|3}:{videoId}`, `draft:approve:{videoId}`, `draft:reject:{videoId}`.

---

## Publishing & Posts (Phase 5)

### `POST /api/posting/run-now`

Protected. Immediately publishes the next `APPROVED` video in the queue across enabled platforms (`INSTAGRAM`, `YOUTUBE`, `FACEBOOK`) and returns `RunNowResponse` (`videoId`, `videoStatus`, `message`, `posts`).

### `GET /api/posts?page=0&size=20`

Protected. Returns paginated platform publish records (`PageResponse<PostResponse>`).

### `POST /api/posts/{id}/retry`

Protected. Retries a `FAILED` platform post record (`PostResponse`) and updates the parent video's `POSTED` / `PARTIAL` status.

---

## Platform Connections & OAuth (Phase 6)

### `GET /api/platforms/status`

Protected. Returns connection status entries for `YOUTUBE`, `INSTAGRAM`, and `FACEBOOK` (`platform`, `connected`, `accountLabel`, `expiresAt`, `detail`).

### `GET /api/connect/youtube/start?frontendOrigin=...`

Protected. Generates a short-lived CSRF `state` and returns `{ "authorizationUrl": "https://accounts.google.com/o/oauth2/v2/auth?..." }`.

### `GET /api/connect/youtube/callback`

Public callback endpoint for Google OAuth2 redirect. Validates `state`, exchanges `code` for encrypted `access_token` and `refresh_token`, fetches the YouTube channel title, and redirects (`302`) to `{frontendOrigin}/settings?youtube=connected` (or `?youtube=error`).

### `DELETE /api/platforms/youtube`

Protected. Removes the stored YouTube OAuth token (`204 No Content`).

---

## Stats & Daily Analytics Reports (Phase 7)

### `GET /api/stats/summary?days=7`

Protected. Returns aggregated `totalViews`, `totalLikes`, `totalComments`, `totalPublishedPosts`, per-platform stats (`YOUTUBE`, `INSTAGRAM`, `FACEBOOK`) with follower counts & deltas, `topPosts` (top 5), and daily `followerTrend` points.

### `GET /api/stats/posts/{postId}`

Protected. Returns latest metrics and historical `PostStat` snapshots for a single published post.

### `POST /api/stats/collect`

Protected. Triggers an immediate metrics and follower snapshot collection pass across recent published posts.

---

## Nexora Website Contract (Phase 8)

When `NEXORA_SYNC_ENABLED=true`, the backend calls:

- `POST {NEXORA_API_URL}/api/products` with header `X-API-Key: {NEXORA_API_KEY}`
- Body:
  ```json
  {
    "name": "Women Kurti Set",
    "category": "Kurtis",
    "gender": "Women",
    "description": "...",
    "affiliateLink": "https://...",
    "imageUrl": "https://...",
    "sourceVideoId": "uuid"
  }
  ```
- Expected response `201 Created`:
  ```json
  {
    "id": "prod_123",
    "slug": "women-kurti-set",
    "url": "https://nexora-collection.vercel.app/products/women-kurti-set"
  }
  ```
