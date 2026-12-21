# AGENTS.md — dapnaecal-api

AI 코딩 에이전트 및 외부 유지보수자를 위한 **답내캘(Dapnaecal) 백엔드** 운영·개발 가이드입니다.

- **Production URL**: `https://dapnaecal.duckdns.org`
- **Frontend Repo**: `kktwan/dapnaecal-web` (로컬: `D:\pra\dapnaecal-web`)
- **Backend Repo**: `kktwan/dapnaecal-api` (로컬: `D:\pra\dapnaecal-api`)

---

## 1. 아키텍처 & 패키지 구조

```text
src/main/java/com/dapnaecal/api/
├── DapnaecalApiApplication.java        # @EnableFeignClients, @EnableScheduling
├── common/
│   ├── config/                         # SecurityConfig, QuerydslConfig, CorsConfig
│   ├── dto/ApiResponse.java            # 표준 응답 래퍼 { success, message, data }
│   ├── exception/                      # BusinessException, GlobalExceptionHandler
│   └── security/                       # JwtTokenProvider, JwtAuthenticationFilter, UserPrincipal
└── domain/
    ├── auth/                           # 이메일/소셜 로그인, OAuth2(Kakao/Google), 닉네임 변경, JWT 연장
    ├── calendar/                       # 개인·공유 캘린더 CRUD, 초대 코드 참여, 멤버 조회
    ├── event/                          # 일정 CRUD(QueryDSL), 댓글, 리마인더(@Scheduled 1분)
    ├── todo/                           # 할 일(Todo) CRUD
    ├── ai/                             # Gemini 3.5 Flash Lite 채팅, 한국어 폴백 파서, 대화 DB 저장
    ├── place/                          # 카카오 로컬 키워드 검색 우선 + OpenStreetMap Nominatim 폴백
    ├── sse/                            # SseEmitter 실시간 알림/동기화 + Notification DB 영구 저장
    ├── push/                           # Web Push(VAPID RFC 8291) 구독/발송/테스트
    └── user/                           # User 엔티티 및 Repository
```

---

## 2. 빌드 및 검증 명령어

- **Java 버전**: **Java 21 필수** (Gradle toolchain 21 설정됨. 로컬 Windows 기본 `JAVA_HOME`이 17인 경우 아래처럼 지정)
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot"
  .\gradlew.bat compileJava --no-daemon
  .\gradlew.bat test --no-daemon
  ```
- **API 스펙**: `GET /v3/api-docs`, `GET /swagger-ui.html`
- **헬스체크**: `GET /actuator/health`

---

## 3. DB 스키마 & Flyway 규칙

- **DBMS**: PostgreSQL (`ddl-auto: validate` — 엔티티 변경 시 반드시 Flyway SQL 추가!)
- **현재 마이그레이션 버전**: `V4` (`src/main/resources/db/migration/`)
  - `V1__init_schema.sql`: 기본 테이블 (`events`, `calendar_members`, `event_comments`, `event_reminders` 등은 `ON DELETE CASCADE`)
  - `V2__add_oauth_columns.sql`: `users` 소셜 로그인 컬럼
  - `V3__add_notifications_and_ai_chat_messages.sql`: `notifications`, `ai_chat_messages`
  - `V4__add_push_subscriptions_and_reminder_sent.sql`: `push_subscriptions`, `event_reminders.sent_at`
- 새 마이그레이션은 반드시 **`V5__...sql`**부터 순차 작성하며, 이미 배포된 `V1~V4` 파일은 절대 수정하지 마세요.

---

## 4. 배포 & 인프라 (Oracle Cloud A1)

- **자동 배포**: `main` 브랜치 푸시 → `.github/workflows/deploy.yml` (`ubuntu-24.04-arm`에서 ARM64 이미지 빌드 → GHCR 푸시 → A1 서버 SSH 접속 후 `/data/dapnaecal/deploy-api.sh` 실행 → Blue-Green 무중단 교체)
- **서버 경로**: `/data/dapnaecal/{docker-compose.app.yml, deploy-api.sh, deploy-web.sh, .env}`
- **공용 인프라**: `infra-postgres`(DB `dapnaecal`), `infra-net` Docker 네트워크, `/data/infra/nginx/conf.d/dapnaecal.conf` (SSE 경로 `proxy_buffering off` 적용됨)
- **문서만 수정 시**: 커밋 메시지에 `[skip ci]`를 붙이면 불필요한 Docker 빌드를 건너뜁니다.

---

## 5. 유지보수 시 주의사항 (Gotchas)

1. **시간대(KST/UTC)**: PostgreSQL `TIMESTAMPTZ`는 UTC로 직렬화될 수 있으므로 `EventController.toDto()`에서 항상 `.withOffsetSameInstant(ZoneOffset.ofHours(9))`로 KST 변환해 반환합니다.
2. **OAuth2 토큰 교환**: Google(`411 Length Required`)과 Kakao(`KOE010`) 오류 방지를 위해 Feign 클라이언트는 반드시 `@RequestBody MultiValueMap<String, String>` + `application/x-www-form-urlencoded` 방식을 유지하세요.
3. **Gemini API 키 보안**: API 키는 URL 쿼리 파라미터가 아닌 `x-goog-api-key` HTTP 헤더로만 전달합니다(Feign 로그 노출 방지).
4. **소셜 닉네임 보호**: 사용자가 앱 내에서 닉네임을 변경한 뒤 카카오/구글로 재로그인할 때 `"카카오 사용자"` / `"구글 사용자"` 기본값으로 덮어쓰지 않도록 `AuthController.completeSocialLogin()` 로직을 유지하세요.
5. **실시간 알림 + 푸시 연동**: `SseNotificationService.pushToast()` 호출 시 `notifications` DB 저장 + SSE 푸시 + `WebPushService.sendPushAsync()`가 한 번에 실행됩니다.
6. **보안**: `.env`, API 키, VAPID 개인키, SSH 키는 절대 커밋하거나 로그에 출력하지 마세요.
