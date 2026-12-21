# dapnaecal-api

**답내캘 (답답해서 내가 만든 AI 캘린더)** 백엔드 REST API 서버입니다.

## Stack
- Java 21, Spring Boot 3.5, Gradle
- Spring Data JPA, QueryDSL 5.1 (Jakarta), Spring Cloud OpenFeign
- PostgreSQL, Flyway
- Spring Security + JWT (Access / Refresh)
- OpenFeign AI 자연어 일정 파싱 (Gemini API + 한국어 규칙 기반 Fallback)
- Springdoc OpenAPI 3 (`/v3/api-docs`, `/swagger-ui.html`)
