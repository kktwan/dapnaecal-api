# dapnaecal-api

**답내캘 (답답해서 내가 만든 AI 캘린더)** 백엔드 REST API 서버입니다.

- **Live Service**: https://dapnaecal.duckdns.org
- **Frontend Repo**: [kktwan/dapnaecal-web](https://github.com/kktwan/dapnaecal-web)
- **Swagger UI**: `/swagger-ui.html` (OpenAPI 3: `/v3/api-docs`)

---

## Tech Stack
- **Runtime / Framework**: Java 21, Spring Boot 3.5, Gradle
- **Database / ORM**: PostgreSQL, Spring Data JPA, QueryDSL 5.1 (Jakarta), Flyway (`V1` ~ `V4`)
- **HTTP Clients**: Spring Cloud OpenFeign (Gemini AI, Kakao/Google OAuth2, Kakao Local Search, Nominatim)
- **Auth / Security**: Spring Security, JWT (Access 30분 + 세션 연장 API / Refresh 14일), Kakao & Google OAuth2
- **Realtime / Push**: Spring SSE (`SseEmitter`), Web Push (`nl.martijndwars:web-push` + BouncyCastle VAPID), `@Scheduled` 1분 리마인더 스케줄러
- **Infra / CI·CD**: Oracle Cloud A1 (ARM64), Docker Compose, Nginx Reverse Proxy (Let's Encrypt HTTPS), GitHub Actions + GHCR Blue-Green 무중단 배포

---

## Key Features & API Overview

| 도메인 | 엔드포인트 | 설명 |
| --- | --- | --- |
| **Auth / Profile** | `POST /api/v1/auth/login`, `/signup`, `/extend`, `GET/PATCH /me` | 이메일 로그인, 닉네임 변경(SSE 동기화), JWT 30분 세션 연장 |
| **OAuth2** | `GET /api/v1/auth/oauth2/{provider}/authorize-url`, `POST .../callback` | 카카오 / 구글 실제 OAuth2 로그인 및 계정 자동 프로비저닝 |
| **Calendar** | `GET/POST /api/v1/calendars`, `DELETE /{id}`, `PATCH /{id}/visibility`, `POST /join/{inviteCode}` | 개인·공유 다중 캘린더, 초대 코드 참여, 연결 멤버 조회, 삭제/나가기 |
| **Event** | `GET/POST /api/v1/events`, `PUT/DELETE /{id}`, `POST /{id}/comments` | QueryDSL 일정 조회, KST(`+09:00`) 정규화, 일정 알림(리마인더), 공유 댓글 + 실시간 SSE 브로드캐스트 |
| **Todo** | `GET/POST /api/v1/todos`, `PATCH /{id}/toggle`, `DELETE /{id}` | 할 일 체크리스트 CRUD |
| **AI Assistant** | `POST /api/v1/ai/chat`, `GET/DELETE /api/v1/ai/chat/history` | Gemini 3.5 Flash Lite 기반 일정 추가·수정·삭제·브리핑·할 일 관리 + 대화 내역 DB 영구 저장 |
| **Place Search** | `GET /api/v1/places/search?q=...` | 카카오 로컬 키워드 검색 우선 + OpenStreetMap Nominatim 폴백 |
| **SSE & Notifications** | `GET /api/v1/sse/stream`, `GET /api/v1/notifications`, `PATCH /read-all`, `DELETE` | 실시간 이벤트 동기화 및 DB 영구 알림함 |
| **Web Push (PWA)** | `GET /api/v1/push/vapid-public-key`, `POST/DELETE /subscribe`, `POST /test` | 안드로이드 Chrome & iOS Safari PWA 잠금화면 푸시 알림 + 1분 리마인더 스케줄러 |

---

## Database Migrations (Flyway)
- `V1__init_schema.sql`: `users`, `refresh_tokens`, `calendars`, `calendar_members`, `events`, `event_reminders`, `event_comments`, `todos`, `ai_parse_logs`
- `V2__add_oauth_columns.sql`: 소셜 로그인 컬럼 (`provider`, `provider_id`, `avatar_url`)
- `V3__add_notifications_and_ai_chat_messages.sql`: 알림함(`notifications`) 및 AI 대화 내역(`ai_chat_messages`) 영구 저장
- `V4__add_push_subscriptions_and_reminder_sent.sql`: 웹 푸시 구독(`push_subscriptions`) 및 리마인더 발송 시각(`event_reminders.sent_at`)

---

## Local Development

```bash
# JDK 21 필요
./gradlew bootRun
```

### 주요 환경 변수 (`.env`)
| 변수 | 설명 |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL 접속 정보 |
| `JWT_SECRET` | JWT 서명 시크릿 키 (32바이트 이상) |
| `GEMINI_API_KEY`, `GEMINI_MODEL` | Google Gemini API 키 및 모델명 (`gemini-3.5-flash-lite`) |
| `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`, `KAKAO_REDIRECT_URI` | 카카오 OAuth2 + 카카오 로컬 장소 검색 REST API 키 |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` | 구글 OAuth2 클라이언트 정보 |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` | Web Push VAPID EC P-256 키 |
| `CORS_ALLOWED_ORIGINS` | 허용 프론트엔드 Origin |

---

## Deployment
`main` 브랜치 푸시 시 `.github/workflows/deploy.yml`이 ARM64 Docker 이미지를 빌드하여 GHCR에 푸시하고, Oracle Cloud A1 서버에서 `deploy/deploy-api.sh`를 통해 Blue-Green 무중단 배포를 수행합니다. 자세한 서버 구성은 [deploy/README.md](deploy/README.md)를 참고하세요.
