# 골목마켓 배포 안내 (AWS Lightsail 서울 + Vercel)

> 운영 서버는 2026-12-01 부터 **AWS Lightsail 서울(2GB, 고정 IP)** 이다.
> 그 전에 쓰던 AWS Academy Learner Lab 안내는 [README-learner-lab.md](README-learner-lab.md) 에 기록으로만 남겨 둔다(다시 켜지 않는다).

```
사용자 ─HTTPS→ Vercel (React 프론트)
                  │  /api/* 를 백엔드로 전달
                  ▼
     Lightsail 서버 한 대 (Docker Compose)
         ├─ Caddy       80/443, HTTPS 인증서 자동 발급
         ├─ Spring Boot  (외부 노출 없음)
         ├─ MySQL 8      (외부 노출 없음)
         └─ 업로드 이미지 볼륨
```

이 Compose 구성은 로컬 Docker에서 실제로 띄워 확인했다. 스키마 자동 적용, HTTPS 경유 API, CORS 허용/차단,
데모 데이터 적재, 이미지 업로드·서빙, 앱 컨테이너 재생성 후 이미지 유지, 운영 로그에 SQL 값이 남지 않음,
메모리(앱 약 290MB · MySQL 약 160MB · Caddy 약 15MB). ARM 이미지는 빌드와 `aarch64` 실행까지 확인했다.

> **계정 가입·카드 등록·인스턴스 생성은 직접 해야 한다.** 요금은 바뀔 수 있으니 만들 때 확인한다.

---

## 0. AWS 계정 준비

1. 개인 AWS 계정에서 **Billing → Budgets** 로 예산 알림(예: 월 $15)을 먼저 만든다.
2. Lightsail 은 정액제다. 인스턴스 요금에 고정 IP(인스턴스에 붙어 있는 동안)·데이터 전송 한도가 포함된다.
   **인스턴스를 지워도 고정 IP 를 놓아주지 않으면 그 IP 에 요금이 나간다.**

---

## 1. 무료 도메인 (DuckDNS)

1. https://www.duckdns.org 에 로그인 → 서브도메인 추가 (예: `golmok-api`)
2. **IP는 3단계에서 고정 IP 를 붙인 뒤** 그 IP로 입력하고 **update ip** 를 누른다(IPv6 칸은 비워 둔다)
3. 최종 주소: `golmok-api.duckdns.org` — 이하 `<도메인>`

고정 IP 라 한 번만 맞추면 된다. 자동 갱신(`duckdns-update.timer`)은 IP 가 바뀌는 Learner Lab 용이라 설치하지 않는다.

---

## 2. 백엔드 이미지 (GitHub)

백엔드 저장소 `main`에 푸시하면 GitHub Actions(`.github/workflows/docker-image.yml`)가
테스트 → 이미지 빌드 → `ghcr.io/leejiseong20/golmok-market:latest` 업로드를 한다.

- **x86과 ARM을 같은 태그에 함께 올린다.** 서버가 자기 CPU에 맞는 것을 자동으로 받는다.
- 서버에서 직접 빌드하지 않는다. Gradle 빌드가 메모리를 많이 써서 작은 서버에서는 느리거나 실패한다.
- 이미지는 공개라 로그인 없이 받아진다. `docker compose pull`이 `unauthorized`로 실패하면
  GitHub 프로필 → **Packages → golmok-market → Package settings → Change visibility → Public**.

---

## 3. 서버 만들기

Lightsail 콘솔 → **Create instance**

| 항목 | 값 |
|---|---|
| 리전 | **서울 (ap-northeast-2)** |
| 플랫폼 · 블루프린트 | Linux/Unix · **OS Only → Ubuntu 24.04 LTS** |
| 네트워크 | **Dual-stack** (IPv4 + IPv6) |
| 플랜 | **메모리 2GB** (앱·MySQL·Caddy 합쳐 약 500MB 라 여유가 있다. 스왑 불필요) |
| SSH 키 | 리전 기본 키 → 콘솔에서 `.pem` 다운로드 |

만들어지면

1. **Networking → Create static IP** 로 고정 IP 를 만들어 인스턴스에 붙인다(재시작해도 IP 가 바뀌지 않는다).
2. 인스턴스 **Networking → IPv4 Firewall** 에 **HTTPS(443)** 를 추가한다. 기본으로 22·80 만 열려 있다.
   IPv6 방화벽도 같은 규칙으로 맞춘다. **3306(MySQL)·8080(앱)은 열지 않는다.**

Lightsail 의 Ubuntu 는 서버 안 방화벽(iptables)이 따로 막혀 있지 않아 콘솔 방화벽만 열면 된다.

### SSH 키 (Windows)

Windows OpenSSH 는 다른 사용자가 읽을 수 있는 키를 거부한다. `chmod` 대신 `icacls` 로 나만 읽게 한다.

```powershell
Move-Item "$env:USERPROFILE\Downloads\LightsailDefaultKey-ap-northeast-2.pem" "$env:USERPROFILE\.ssh\golmok-lightsail.pem"
icacls "$env:USERPROFILE\.ssh\golmok-lightsail.pem" /inheritance:r /grant:r "$($env:USERNAME):(R)"
ssh -i "$env:USERPROFILE\.ssh\golmok-lightsail.pem" ubuntu@<고정 IP>
```

---

## 4. 서버 준비 (Docker)

Docker 공식 apt 저장소로 설치한다.

```bash
sudo apt-get update && sudo apt-get install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo usermod -aG docker ubuntu
exit   # 다시 접속해야 docker 그룹이 적용된다
```

---

## 5. 실행

```bash
git clone https://github.com/leejiseong20/golmok-market.git ~/golmok-market
cd ~/golmok-market/deploy
```

`.env` 를 만든다. **비밀값은 서버에서 새로 만들고 화면에 출력하지 않는다.** 로컬에서 쓰던 값을 재사용하지 않는다.

```bash
umask 077
{
  echo "DOMAIN=<도메인>"
  echo "DUCKDNS_TOKEN="
  echo "CORS_ALLOWED_ORIGINS=https://golmok-market-frontend.vercel.app"
  echo "MYSQL_ROOT_PASSWORD=$(openssl rand -base64 24)"
  echo "DB_USERNAME=golmok"
  echo "DB_PASSWORD=$(openssl rand -base64 24)"
  echo "JWT_SECRET=$(openssl rand -base64 32)"
} > .env
bash vapid-setup.sh      # 웹 푸시 키 쌍을 만들어 .env 에 붙인다(개인키는 출력하지 않음)
```

VAPID 키를 새로 만들면 예전 서버에서 켠 휴대폰 알림 구독은 모두 무효가 된다(다시 켜야 한다).

```bash
docker compose up -d
docker compose logs -f app    # "Started GolmokMarketApplication" 이 나오면 Ctrl+C
curl https://<도메인>/api/categories
```

첫 기동 때 `golmok_schema_v2.sql`이 자동으로 실행된다(DB 볼륨이 비어 있을 때만).
HTTPS 인증서는 Caddy가 자동 발급한다. **DuckDNS 가 새 IP 를 가리킨 뒤에** 띄워야 한다 —
옛 IP 를 가리키는 동안 띄우면 발급이 실패하고 재시도가 쌓인다(`nslookup <도메인> 8.8.8.8` 로 먼저 확인).

---

## 6. 데모 데이터

```bash
bash seed-demo.sh
```

데모 계정 4개를 가입 API로 만들고, 상품 30개·찜·거래를 넣는다. 로그인: `demo4@golmok.test` / `Golmok123!`

**주의**: 데모 비밀번호가 공개돼 있으므로 누구나 로그인해 데모 상품을 고치거나 지울 수 있다. 망가지면 다시 넣는다.
두 번 실행하면 상품이 중복되므로 먼저 정리한다.

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot golmok' < ../scripts/clean_demo_data.sql
bash seed-demo.sh
```

**관리자 계정**은 API 로 만들 수 없다. 가입한 뒤 DB 에서 직접 지정한다.

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot golmok' \
  <<< "UPDATE users SET role = 'ADMIN' WHERE email = '<내 이메일>';"
```

---

## 7. 프론트 (Vercel)

프론트는 이미 https://golmok-market-frontend.vercel.app 에 있고, `vercel.json` 이 `/api/*` 를 `<도메인>` 으로 전달한다.
도메인을 유지하면 서버를 옮겨도 프론트는 바꿀 것이 없다.

처음 만든다면:

1. 프론트 저장소의 `vercel.json`에서 `YOUR_SUBDOMAIN.duckdns.org`를 `<도메인>`으로 바꿔 커밋·푸시
2. https://vercel.com → **Add New → Project** → `golmok-market-frontend` 가져오기
   (Framework: Vite, 나머지 기본값) → **Deploy**
3. **서버의 `.env`에서 `CORS_ALLOWED_ORIGINS`를 발급된 주소로 맞추고 `docker compose up -d app`**

**이 값을 빠뜨리면 목록은 보이는데 로그인만 403이 난다.**
Vercel이 요청을 전달할 때 브라우저의 Origin(Vercel 주소)이 그대로 백엔드에 가기 때문이다.

---

## 새 버전 배포

1. 백엔드 `main`에 푸시 → GitHub Actions 완료 확인
2. 서버에서

```bash
cd ~/golmok-market && git pull     # 설정 파일이 바뀌었을 수 있다
cd deploy
docker compose pull app
docker compose up -d app
```

업로드 이미지와 DB는 볼륨에 있어 컨테이너를 바꿔도 남는다.
**`docker compose down -v`는 볼륨(DB·이미지·인증서)까지 지운다. 운영에서 쓰지 않는다.**

### 설정 파일(Caddyfile)을 바꿨다면 컨테이너를 **다시 만들어야** 한다

`Caddyfile` 은 파일 하나를 컨테이너 안에 연결(bind mount)한다. `git pull` 은 파일을 고치는 게 아니라
**새 파일로 바꿔 놓기 때문에**, 돌고 있는 컨테이너는 예전 파일을 계속 붙들고 있다.
그래서 `caddy reload` 를 해도 "config is unchanged" 가 나오고 새 설정이 반영되지 않는다(2026-09-23 실제로 겪었다).

```bash
docker compose exec -T caddy caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile  # 먼저 검사
docker compose up -d --force-recreate caddy                                                    # 다시 만들어야 반영된다
curl -s -D - -o /dev/null https://<도메인>/api/categories | grep -i strict-transport            # 확인
```

**검사를 먼저 한다.** 잘못된 설정으로 다시 만들면 Caddy 가 뜨지 못해 사이트 전체가 내려간다.
앱(`app`)은 이미지를 통째로 바꾸므로 이 문제가 없다.

---

## 백업

서버가 망가지거나 지워질 때를 대비한다. **서버 안에만 두면 서버와 함께 사라지므로, 내 PC 로 가져와 보관한다.**

`backup.sh` 가 DB 덤프와 업로드 사진을 `~/backups` 에 받고(권한 600), 덤프가 끝까지 받아졌는지·압축이 깨지지 않았는지 확인한 뒤
14일(`BACKUP_KEEP_DAYS`) 지난 파일을 지운다. 비밀번호는 컨테이너 안의 환경변수를 쓰므로 명령줄에 남지 않는다.

```bash
cd ~/golmok-market/deploy
./backup.sh                       # 손으로 한 번 받아 본다
```

**매일 자동으로 받기** (systemd timer, 한국 시간 새벽 4시 30분 · 꺼져 있던 동안 걸렀으면 켜질 때 한 번)

```bash
sudo cp golmok-backup.service golmok-backup.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now golmok-backup.timer
systemctl list-timers golmok-backup.timer   # 다음 실행 시각 확인(UTC 로 19:30 이 한국 04:30)
journalctl -u golmok-backup.service -n 20   # 결과 확인
```

**내 PC 로 가져오기** (PowerShell)

```powershell
scp -i "$env:USERPROFILE\.ssh\golmok-lightsail.pem" "ubuntu@<고정 IP>:~/backups/golmok-*" .
```

## 복구

```bash
./restore.sh <대상DB> <db.sql.gz> [uploads.tar.gz]
```

대상 DB 이름을 직접 적어야 한다(기본값을 두면 연습하려다 운영 DB 를 덮어쓴다).
운영 DB(`golmok`)에 복구할 때만 `CONFIRM=yes` 가 더 필요하고, 사진 복구는 운영 볼륨이 하나뿐이라 연습용 DB 에서는 막아 둔다.

**연습은 임시 DB 로 한다.** 실제로 해 보지 않은 복구 절차는 없는 것과 같다.

```bash
./restore.sh golmok_restore_check ~/backups/golmok-db-2026-12-01.sql.gz
# 운영과 행 수·내용이 같은지 비교한 뒤
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -e "DROP DATABASE golmok_restore_check;"'
```

운영에 되돌릴 때:

```bash
CONFIRM=yes ./restore.sh golmok ~/backups/golmok-db-<날짜>.sql.gz ~/backups/golmok-uploads-<날짜>.tar.gz
docker compose restart app
```

---

## 문제 해결

| 증상 | 원인 · 조치 |
|---|---|
| `https://<도메인>` 접속 불가·인증서 발급 실패 | Lightsail 방화벽에 **443** 을 열었는지(IPv4·IPv6) / DuckDNS IP가 고정 IP와 같은지. `docker compose logs caddy` |
| 목록은 되는데 로그인·가입만 403 | `CORS_ALLOWED_ORIGINS`에 Vercel 주소가 없다. 7단계 |
| `docker compose pull` 이 `no matching manifest` | 이미지에 서버 CPU 종류가 없다. GitHub Actions가 `linux/amd64,linux/arm64` 둘 다 올렸는지 확인 |
| 앱이 계속 재시작 | `docker compose logs app`. "JVM 기본 시간대가 …" 오류면 이미지를 바꾸지 말고 최신 이미지를 쓴다 |
| 카테고리·동네 이름이 깨짐 | 스키마 파일의 `SET NAMES utf8mb4` 적용 전에 만든 DB. 데이터가 없다면 `docker compose down -v` 후 재기동 |
| 도메인이 갑자기 다른 IP 를 가리킴 | 예전 Learner Lab 서버를 다시 켜면 그 서버의 `duckdns-update.timer` 가 도메인을 가져간다. 랩을 켜지 않는다 |
| 사진이 안 보임 | 데모 상품 사진은 외부(picsum.photos) 주소다. 직접 올린 사진은 `/api/images/...` |

## 알려진 한계

- **서버 한 대**라 장애 시 전체가 멈춘다. 백업은 매일 자동이지만 서버 안에 쌓이므로 주기적으로 PC 로 가져온다.
- **이미지가 서버 디스크 볼륨**에 있다. 서버를 지우면 함께 사라진다. 오브젝트 스토리지 이전은 후속 과제.
- 채팅(WebSocket)은 Vercel을 거치지 못하므로 브라우저가 `wss://<도메인>`으로 직접 연결한다.
  Caddy는 WebSocket을 그대로 전달하므로 서버 구성은 바꿀 필요가 없다.
