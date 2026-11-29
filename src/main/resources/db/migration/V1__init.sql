CREATE TABLE videos (
  id                  UUID PRIMARY KEY,
  storage_key         TEXT NOT NULL,
  public_url          TEXT,
  affiliate_link      TEXT NOT NULL,
  note                TEXT,
  product_name        TEXT,
  category            TEXT,
  gender              TEXT,
  description         TEXT,
  image_key           TEXT,
  image_url           TEXT,
  image_second        NUMERIC(4,1) DEFAULT 2.0,
  duration_sec        NUMERIC(6,1),
  status              TEXT NOT NULL,
  queue_position      INTEGER,
  website_product_id  TEXT,
  website_product_url TEXT,
  error_message       TEXT,
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  approved_at         TIMESTAMPTZ,
  posted_at           TIMESTAMPTZ
);

CREATE INDEX idx_videos_status_queue ON videos (status, queue_position);
CREATE INDEX idx_videos_created_at ON videos (created_at);

CREATE TABLE settings (
  id                  INTEGER PRIMARY KEY CHECK (id = 1),
  posts_per_day       INTEGER NOT NULL DEFAULT 1,
  post_times          TEXT[]  NOT NULL DEFAULT '{19:00}',
  today_override      INTEGER,
  today_override_date DATE,
  paused              BOOLEAN NOT NULL DEFAULT FALSE,
  brand_handle        TEXT,
  caption_language    TEXT NOT NULL DEFAULT 'en',
  categories          TEXT[]  NOT NULL DEFAULT '{}',
  genders             TEXT[]  NOT NULL DEFAULT '{Women,Men,Kids,Unisex}',
  image_second        NUMERIC(4,1) NOT NULL DEFAULT 2.0,
  auto_publish        BOOLEAN NOT NULL DEFAULT FALSE,
  platforms_enabled   TEXT[]  NOT NULL DEFAULT '{INSTAGRAM,YOUTUBE,FACEBOOK}',
  report_time         TEXT    NOT NULL DEFAULT '21:30',
  low_queue_threshold INTEGER NOT NULL DEFAULT 2
);

INSERT INTO settings (id) VALUES (1);

CREATE TABLE post_runs (
  id         UUID PRIMARY KEY,
  run_date   DATE NOT NULL,
  slot       TEXT NOT NULL,
  video_id   UUID REFERENCES videos(id),
  status     TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (run_date, slot)
);

CREATE INDEX idx_post_runs_video_id ON post_runs (video_id);
CREATE INDEX idx_post_runs_run_date ON post_runs (run_date);

CREATE TABLE posts (
  id               UUID PRIMARY KEY,
  video_id         UUID NOT NULL REFERENCES videos(id),
  platform         TEXT NOT NULL,
  caption          TEXT,
  title            TEXT,
  platform_post_id TEXT,
  post_url         TEXT,
  status           TEXT NOT NULL,
  attempts         INTEGER NOT NULL DEFAULT 0,
  error_message    TEXT,
  published_at     TIMESTAMPTZ,
  UNIQUE (video_id, platform)
);

CREATE INDEX idx_posts_video_id ON posts (video_id);
CREATE INDEX idx_posts_status_published_at ON posts (status, published_at);

CREATE TABLE post_stats (
  id                 UUID PRIMARY KEY,
  post_id            UUID NOT NULL REFERENCES posts(id),
  collected_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  views              BIGINT,
  likes              BIGINT,
  comments           BIGINT,
  shares             BIGINT,
  saves              BIGINT,
  subscribers_gained INTEGER
);

CREATE INDEX idx_post_stats_post_id_collected_at ON post_stats (post_id, collected_at);

CREATE TABLE follower_snapshots (
  id            UUID PRIMARY KEY,
  platform      TEXT NOT NULL,
  snapshot_date DATE NOT NULL,
  followers     BIGINT NOT NULL,
  UNIQUE (platform, snapshot_date)
);

CREATE TABLE platform_tokens (
  platform      TEXT PRIMARY KEY,
  access_token  TEXT,
  refresh_token TEXT,
  expires_at    TIMESTAMPTZ,
  extra         JSONB,
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
