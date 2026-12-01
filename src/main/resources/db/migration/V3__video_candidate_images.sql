ALTER TABLE videos
  ADD COLUMN IF NOT EXISTS candidate_images JSONB;
