-- ============================================================
-- 2026-12-01 운영 일회성: 데모 계정에 동네 인증 넣기
--
-- 왜: 데모 시드가 데모 계정의 동네를 넣지 않아, demo4 로 상품을 올리려면 직접 동네를
--     인증해야 했다. 같은 날 데모 보호에서 동네 인증까지 막는 바람에 상품 등록이 막혔다.
--     코드는 인증(추가)을 다시 허용했고, 이 스크립트로 처음부터 동네가 있게 한다.
--
-- 이미 그 사람이 동네를 하나라도 갖고 있으면 건드리지 않는다(대표가 둘이 되지 않게).
-- 여러 번 실행해도 안전하다.
--
-- 실행(서버의 deploy 폴더에서):
--   docker compose exec -T mysql sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 golmok' \
--     < ../scripts/fix_2026_12_01_demo_regions.sql
-- ============================================================
SET NAMES utf8mb4;

INSERT INTO user_regions (user_id, region_id, is_primary, verify_count, verified_at)
SELECT u.id, r.id, TRUE, 1, NOW()
FROM users u
JOIN regions r ON r.dong = CASE u.email
    WHEN 'demo1@golmok.test' THEN '역삼동'
    WHEN 'demo2@golmok.test' THEN '서교동'
    WHEN 'demo3@golmok.test' THEN '성수동'
    WHEN 'demo4@golmok.test' THEN '역삼동'
  END
WHERE u.email IN ('demo1@golmok.test', 'demo2@golmok.test', 'demo3@golmok.test', 'demo4@golmok.test')
  AND NOT EXISTS (SELECT 1 FROM user_regions ur WHERE ur.user_id = u.id);

SELECT u.email, r.dong, ur.is_primary
FROM user_regions ur JOIN users u ON u.id = ur.user_id JOIN regions r ON r.id = ur.region_id
WHERE u.email LIKE 'demo_@golmok.test'
ORDER BY u.email;
