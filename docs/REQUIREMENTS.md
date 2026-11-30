# Many Post — Requirements

Many Post automates Meesho affiliate video marketing for **Nexora Collections**.

## Core Workflow

1. Weekly video uploads directly to Cloudinary (default, or optional Cloudflare R2) from the admin dashboard (max 100 MB video / 10 MB image).
2. Backend probes video (vertical aspect ratio, <= 90s, <= 100 MB), extracts candidate frames and context frames via `ffmpeg`/`ffprobe`.
3. Gemini generates draft product details (`productName`, `category`, `gender`, `description`).
4. Owner reviews and approves drafts via Telegram inline buttons or the web dashboard.
5. Scheduler runs in `Asia/Kolkata` (IST) and publishes approved queued videos to Instagram Reels, YouTube Shorts, and Facebook Page Reels with AI-generated (or fallback template) captions and Meesho brand tagging.
6. Approved products sync to the Nexora Collections website via `WebsiteClient`.
7. Stats collector polls metrics every 6 hours and follower snapshots daily; daily report is sent to Telegram at the configured `reportTime`.
