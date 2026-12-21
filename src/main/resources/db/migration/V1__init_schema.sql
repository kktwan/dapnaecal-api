-- Dapnaecal (답내캘) Initial Schema (PostgreSQL)

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(120) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    name          VARCHAR(60)  NOT NULL,
    timezone      VARCHAR(50)  NOT NULL DEFAULT 'Asia/Seoul',
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE refresh_tokens (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(255) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ  NOT NULL,
    revoked    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens(user_id);

CREATE TABLE calendars (
    id          BIGSERIAL PRIMARY KEY,
    owner_id    BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name        VARCHAR(80)  NOT NULL,
    description VARCHAR(255),
    color       VARCHAR(20)  NOT NULL DEFAULT '#3182F6',
    type        VARCHAR(20)  NOT NULL DEFAULT 'PERSONAL',
    is_default  BOOLEAN      NOT NULL DEFAULT FALSE,
    invite_code VARCHAR(40)  UNIQUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_calendars_owner_id ON calendars(owner_id);

CREATE TABLE calendar_members (
    id           BIGSERIAL PRIMARY KEY,
    calendar_id  BIGINT      NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
    user_id      BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role         VARCHAR(20) NOT NULL DEFAULT 'EDITOR',
    custom_color VARCHAR(20),
    is_visible   BOOLEAN     NOT NULL DEFAULT TRUE,
    joined_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (calendar_id, user_id)
);
CREATE INDEX idx_calendar_members_user_id ON calendar_members(user_id);

CREATE TABLE events (
    id             BIGSERIAL PRIMARY KEY,
    calendar_id    BIGINT       NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
    creator_id     BIGINT       NOT NULL REFERENCES users(id),
    title          VARCHAR(150) NOT NULL,
    description    TEXT,
    location       VARCHAR(200),
    start_at       TIMESTAMPTZ  NOT NULL,
    end_at         TIMESTAMPTZ  NOT NULL,
    is_all_day     BOOLEAN      NOT NULL DEFAULT FALSE,
    rrule          VARCHAR(255),
    color_override VARCHAR(20),
    source         VARCHAR(20)  NOT NULL DEFAULT 'MANUAL',
    metadata       JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_events_cal_range ON events(calendar_id, start_at, end_at);

CREATE TABLE event_reminders (
    id             BIGSERIAL PRIMARY KEY,
    event_id       BIGINT      NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    minutes_before INT         NOT NULL,
    channel        VARCHAR(20) NOT NULL DEFAULT 'APP'
);
CREATE INDEX idx_event_reminders_event_id ON event_reminders(event_id);

CREATE TABLE event_comments (
    id         BIGSERIAL PRIMARY KEY,
    event_id   BIGINT      NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content    TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_event_comments_event_id ON event_comments(event_id, created_at);

CREATE TABLE todos (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    calendar_id  BIGINT       REFERENCES calendars(id) ON DELETE SET NULL,
    title        VARCHAR(150) NOT NULL,
    due_date     DATE,
    is_completed BOOLEAN      NOT NULL DEFAULT FALSE,
    priority     VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM',
    sort_order   INT          NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_todos_user_due ON todos(user_id, due_date);

CREATE TABLE ai_parse_logs (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    raw_input     TEXT        NOT NULL,
    parsed_result JSONB       NOT NULL,
    provider      VARCHAR(30) NOT NULL,
    accepted      BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
