# 답내캘 (dapnaecal) Oracle Cloud A1 무중단(Blue-Green) 배포 가이드

대상 서버: `161.33.132.171` (Oracle A1 ARM64, `infra-nginx` + `infra-postgres` + `infra-net`)  
도메인: `https://dapnaecal.duckdns.org`

---

## 1. 사전 준비 (1회만)

1. **DuckDNS**: `dapnaecal.duckdns.org` → `161.33.132.171` 등록
2. **카카오 / 구글 OAuth 운영 Redirect URI 추가**:
   - 카카오 Developers → `카카오 로그인 → 일반 → Redirect URI`:
     `https://dapnaecal.duckdns.org/oauth/callback/kakao`
   - Google Cloud Console → OAuth 클라이언트:
     - 자바스크립트 원본: `https://dapnaecal.duckdns.org`
     - 리디렉션 URI: `https://dapnaecal.duckdns.org/oauth/callback/google`
3. **GitHub Repository Secrets 등록** (`dapnaecal-api`, `dapnaecal-web` 양쪽 레포 Settings → Secrets and variables → Actions):
   - `A1_HOST`: `161.33.132.171`
   - `A1_USER`: `ubuntu`
   - `A1_SSH_KEY`: `~/.ssh/a1.key` 전체 내용

---

## 2. A1 서버 초기 세팅 (SSH 접속 후 1회만)

```bash
ssh -i ~/.ssh/a1.key ubuntu@161.33.132.171

# 1) 디렉토리 생성
sudo mkdir -p /data/dapnaecal && sudo chown -R ubuntu:ubuntu /data/dapnaecal

# 2) 공용 PostgreSQL(infra-postgres)에 dapnaecal DB & 계정 생성
docker exec -it infra-postgres psql -U postgres -c "CREATE USER dapnaecal WITH PASSWORD '강력한비밀번호';"
docker exec -it infra-postgres psql -U postgres -c "CREATE DATABASE dapnaecal OWNER dapnaecal;"

# 3) 로컬에서 deploy 파일 업로드 (Windows PowerShell에서 실행)
# scp -i ~/.ssh/a1.key D:\pra\dapnaecal-api\deploy\docker-compose.app.yml ubuntu@161.33.132.171:/data/dapnaecal/
# scp -i ~/.ssh/a1.key D:\pra\dapnaecal-api\deploy\deploy-api.sh D:\pra\dapnaecal-api\deploy\deploy-web.sh ubuntu@161.33.132.171:/data/dapnaecal/
# scp -i ~/.ssh/a1.key D:\pra\dapnaecal-api\deploy\.env.example ubuntu@161.33.132.171:/data/dapnaecal/.env

# 4) 실행 권한 부여 & .env 값 채우기
chmod +x /data/dapnaecal/deploy-api.sh /data/dapnaecal/deploy-web.sh
nano /data/dapnaecal/.env

# 5) Nginx upstream include 파일 초기화
echo 'set $dapnaecal_api_url dapnaecal-api-blue;' > /data/infra/nginx/conf.d/dapnaecal-api-url.inc
echo 'set $dapnaecal_web_url dapnaecal-web-blue;' > /data/infra/nginx/conf.d/dapnaecal-web-url.inc
```

---

## 3. HTTPS 인증서 발급 (Certbot) & Nginx 적용

```bash
# 1) 먼저 80포트용 임시 설정으로 certbot 인증서 발급
cat <<'EOF' > /data/infra/nginx/conf.d/dapnaecal.conf
server {
    listen 80;
    server_name dapnaecal.duckdns.org;
    location /.well-known/acme-challenge/ { root /var/www/certbot; }
}
EOF
docker exec infra-nginx nginx -t && docker exec infra-nginx nginx -s reload

docker run --rm --volumes-from infra-nginx \
  -v /data/infra/certbot/conf:/etc/letsencrypt \
  -v /data/infra/certbot/www:/var/www/certbot \
  certbot/certbot certonly --webroot -w /var/www/certbot \
  -d dapnaecal.duckdns.org --non-interactive --agree-tos --register-unsafely-without-email

# 2) 인증서 발급 완료 후 정식 dapnaecal.conf 복사 & 리로드
# (로컬에서) scp -i ~/.ssh/a1.key D:\pra\dapnaecal-api\deploy\nginx\dapnaecal.conf ubuntu@161.33.132.171:/data/infra/nginx/conf.d/
docker exec infra-nginx nginx -t && docker exec infra-nginx nginx -s reload
```

---

## 4. 자동 무중단 배포 (이후부터는 `git push`만!)

- `dapnaecal-api` `main` push → ARM64 GHCR 빌드 → `dapnaecal-api-blue/green` 헬스체크 후 무중단 전환
- `dapnaecal-web` `main` push → ARM64 GHCR 빌드 → `dapnaecal-web-blue/green` 헬스체크 후 무중단 전환
