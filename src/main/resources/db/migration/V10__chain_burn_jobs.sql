CREATE TABLE chain_burn_jobs (
 id bigint(20) NOT NULL AUTO_INCREMENT,
 address char(42) NOT NULL,
 status varchar(20) NOT NULL,
 attempts int(11) NOT NULL DEFAULT 0,
 empty_checks int(11) NOT NULL DEFAULT 0,
 next_attempt_at datetime NOT NULL,
 last_error varchar(500) DEFAULT NULL,
 created_at datetime NOT NULL DEFAULT current_timestamp(),
 updated_at datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
 PRIMARY KEY(id), KEY idx_chain_burn_jobs_status_next(status,next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
