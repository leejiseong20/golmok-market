-- ============================================================
-- 비밀번호 변경 시각 칸 추가 (2026-12-01)
--
-- 비밀번호를 바꾸면 그 전에 발급된 access token 을 곧바로 막는다. 인증 필터가 토큰 발급 시각을
-- 이 값과 비교한다(UserAccessCache). 기존 회원은 NULL 이라 아무 토큰도 막히지 않는다.
--
-- 순서가 중요하다. 앱은 ddl-auto: validate 라서 칸이 없으면 **시작하지 못한다.**
-- 반드시 새 이미지를 올리기 전에 이 스크립트를 먼저 실행한다. 실행 전에 백업을 받는다(deploy/backup.sh).
--
--   서버(Ubuntu)에서:
--   cd ~/golmok-market && git pull --ff-only && cd deploy
--   ./backup.sh
--   docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot golmok' \
--     < ../scripts/migration_2026_12_01_password_changed_at.sql
--   docker compose pull app && docker compose up -d app
--
-- 칸이 이미 있으면 "Duplicate column name" 오류로 멈춘다(두 번 실행해도 데이터는 바뀌지 않는다).
-- ============================================================

SET NAMES utf8mb4;

ALTER TABLE users
    ADD COLUMN password_changed_at DATETIME(3) NULL
        COMMENT '비밀번호를 바꾼 시각. 이보다 먼저 발급된 access token 은 무효'
        AFTER last_login_at;
