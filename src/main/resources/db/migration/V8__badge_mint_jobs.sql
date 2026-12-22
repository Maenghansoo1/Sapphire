-- 배지 온체인 발급 outbox(TODO_3/C3). last_error에는 사유 코드만 저장.
-- 탈퇴(D1)가 user_badges 삭제 전에 이 행을 지운다(CASCADE 없음).
CREATE TABLE `badge_mint_jobs` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `user_badge_id` bigint(20) NOT NULL,
  `status` varchar(20) NOT NULL,
  `attempts` int(11) NOT NULL DEFAULT 0,
  `next_attempt_at` datetime NOT NULL,
  `last_error` varchar(500) DEFAULT NULL,
  `tx_hash` char(66) DEFAULT NULL,
  `sent_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_badge_mint_jobs_badge` (`user_badge_id`),
  KEY `idx_badge_mint_jobs_status_next` (`status`, `next_attempt_at`),
  CONSTRAINT `fk_badge_mint_jobs_badge` FOREIGN KEY (`user_badge_id`) REFERENCES `user_badges` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
