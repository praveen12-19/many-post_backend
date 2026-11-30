ALTER TABLE videos
  ADD COLUMN IF NOT EXISTS video_deleted_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_videos_posted_cleanup
  ON videos (status, posted_at)
  WHERE video_deleted_at IS NULL;
