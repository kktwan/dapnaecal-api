-- Add Google Calendar 2-way sync token table and google_event_id mapping

CREATE TABLE google_calendar_tokens (
    id             BIGSERIAL PRIMARY KEY,
    user_id        BIGINT       NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    google_email   VARCHAR(150),
    calendar_id    BIGINT       REFERENCES calendars(id) ON DELETE SET NULL,
    access_token   TEXT         NOT NULL,
    refresh_token  TEXT,
    expires_at     TIMESTAMPTZ  NOT NULL,
    last_synced_at TIMESTAMPTZ,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

ALTER TABLE events
    ADD COLUMN IF NOT EXISTS google_event_id VARCHAR(255);
CREATE INDEX IF NOT EXISTS idx_events_google_event_id ON events(google_event_id);
