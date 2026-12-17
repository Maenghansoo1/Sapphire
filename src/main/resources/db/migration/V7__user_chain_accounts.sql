-- 사용자 ↔ 익명 온체인 주소(TODO_3/C2). 개인키·시드 컬럼 없음.
-- 탈퇴(D1)가 users 삭제 전에 이 행을 지운다. CASCADE 없음.
CREATE TABLE `user_chain_accounts` (
  `user_id` bigint(20) NOT NULL,
  `address` char(42) NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uk_user_chain_accounts_address` (`address`),
  CONSTRAINT `fk_user_chain_accounts_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
