-- DEAD 재시도는 잡별 한 번만 허용. 기존 발급의 네트워크/컨트랙트 변경을 감지한다.
ALTER TABLE `badge_mint_jobs` ADD COLUMN `dead_retries` int(11) NOT NULL DEFAULT 0;
ALTER TABLE `user_badges` ADD COLUMN `contract_address` char(42) DEFAULT NULL;
