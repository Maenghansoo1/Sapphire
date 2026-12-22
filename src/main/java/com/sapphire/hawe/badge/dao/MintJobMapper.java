package com.sapphire.hawe.badge.dao;

import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.badge.dto.ChainStatusResponse.ErrorCount;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MintJobMapper {
	@Update("UPDATE badge_mint_jobs SET status='PENDING', attempts=#{attempts}, tx_hash=NULL, sent_at=NULL, "
			+ "next_attempt_at=#{nextAttemptAt}, last_error=#{lastError} WHERE id=#{id} AND status='SENT'")
	int markStuckRetry(@Param("id") Long id, @Param("attempts") int attempts,
			@Param("nextAttemptAt") LocalDateTime nextAttemptAt, @Param("lastError") String lastError);

	@Update("UPDATE badge_mint_jobs SET status='PENDING', attempts=0, dead_retries=1, tx_hash=NULL, sent_at=NULL, "
			+ "next_attempt_at=#{now}, last_error='DEAD_RETRY' WHERE id=#{id} AND status='DEAD' AND dead_retries=0")
	int markDeadRetry(@Param("id") Long id, @Param("now") LocalDateTime now);

	@Update("UPDATE badge_mint_jobs SET status='SENT', tx_hash=#{hash}, sent_at=#{now}, last_error='RATE_LIMITED' "
			+ "WHERE id=#{id} AND status='PENDING'")
	int markRateLimitedSent(@Param("id") Long id, @Param("hash") String hash, @Param("now") LocalDateTime now);

	@Select("SELECT id FROM badge_mint_jobs WHERE status='DEAD' AND dead_retries=0 AND updated_at <= #{before} ORDER BY updated_at,id LIMIT #{limit}")
	List<Long> findDeadRetryIds(@Param("before") LocalDateTime before, @Param("limit") int limit);

	@Select("SELECT MIN(created_at) FROM badge_mint_jobs WHERE status='PENDING'")
	LocalDateTime oldestPending();
	@Select("SELECT MIN(sent_at) FROM badge_mint_jobs WHERE status='SENT'")
	LocalDateTime oldestSent();
	@ConstructorArgs({@Arg(column="code", javaType=String.class), @Arg(column="count", javaType=long.class)})
	@Select("SELECT last_error AS code, COUNT(*) AS count FROM badge_mint_jobs WHERE status IN ('PENDING','SENT','DEAD') "
			+ "AND last_error IS NOT NULL GROUP BY last_error ORDER BY COUNT(*) DESC,last_error LIMIT 5")
	List<ErrorCount> lastErrorCodes();

	String TARGET = "SELECT j.id AS job_id, j.user_badge_id, b.user_id, b.badge_code, "
			+ "b.status AS badge_status, j.status AS job_status, j.attempts, j.tx_hash, j.sent_at "
			+ "FROM badge_mint_jobs j JOIN user_badges b ON b.id = j.user_badge_id ";

	@Insert("INSERT IGNORE INTO badge_mint_jobs (user_badge_id, status, attempts, next_attempt_at) "
			+ "VALUES (#{userBadgeId}, 'PENDING', 0, #{nextAttemptAt})")
	int insertIgnore(@Param("userBadgeId") Long userBadgeId, @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

	@ConstructorArgs({
		@Arg(column = "job_id", javaType = Long.class),
		@Arg(column = "user_badge_id", javaType = Long.class),
		@Arg(column = "user_id", javaType = Long.class),
		@Arg(column = "badge_code", javaType = String.class),
		@Arg(column = "badge_status", javaType = BadgeStatus.class),
		@Arg(column = "job_status", javaType = MintJobStatus.class),
		@Arg(column = "attempts", javaType = int.class),
		@Arg(column = "tx_hash", javaType = String.class),
		@Arg(column = "sent_at", javaType = LocalDateTime.class)
	})
	@Select(TARGET + "WHERE j.status = 'PENDING' AND j.next_attempt_at <= #{now} ORDER BY j.next_attempt_at, j.id LIMIT #{limit}")
	List<MintJobTarget> findDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

	@ConstructorArgs({
		@Arg(column = "job_id", javaType = Long.class),
		@Arg(column = "user_badge_id", javaType = Long.class),
		@Arg(column = "user_id", javaType = Long.class),
		@Arg(column = "badge_code", javaType = String.class),
		@Arg(column = "badge_status", javaType = BadgeStatus.class),
		@Arg(column = "job_status", javaType = MintJobStatus.class),
		@Arg(column = "attempts", javaType = int.class),
		@Arg(column = "tx_hash", javaType = String.class),
		@Arg(column = "sent_at", javaType = LocalDateTime.class)
	})
	@Select(TARGET + "WHERE j.status = 'SENT' ORDER BY j.sent_at, j.id LIMIT #{limit}")
	List<MintJobTarget> findSent(@Param("limit") int limit);

	@ConstructorArgs({
		@Arg(column = "job_id", javaType = Long.class),
		@Arg(column = "user_badge_id", javaType = Long.class),
		@Arg(column = "user_id", javaType = Long.class),
		@Arg(column = "badge_code", javaType = String.class),
		@Arg(column = "badge_status", javaType = BadgeStatus.class),
		@Arg(column = "job_status", javaType = MintJobStatus.class),
		@Arg(column = "attempts", javaType = int.class),
		@Arg(column = "tx_hash", javaType = String.class),
		@Arg(column = "sent_at", javaType = LocalDateTime.class)
	})
	@Select(TARGET + "WHERE j.id = #{id}")
	MintJobTarget findTarget(@Param("id") Long id);

	@Update("UPDATE badge_mint_jobs SET status = 'SENT', tx_hash = #{txHash}, sent_at = #{sentAt}, "
			+ "attempts = attempts + 1, last_error = #{lastError} WHERE id = #{id} AND status = 'PENDING'")
	int markSent(@Param("id") Long id, @Param("txHash") String txHash, @Param("sentAt") LocalDateTime sentAt, @Param("lastError") String lastError);

	@Update("UPDATE badge_mint_jobs SET attempts = #{attempts}, next_attempt_at = #{nextAttemptAt}, last_error = #{lastError} "
			+ "WHERE id = #{id} AND status = 'PENDING'")
	int markRetry(@Param("id") Long id, @Param("attempts") int attempts, @Param("nextAttemptAt") LocalDateTime nextAttemptAt, @Param("lastError") String lastError);

	@Update("UPDATE badge_mint_jobs SET status = 'DONE', last_error = NULL WHERE id = #{id} AND status = #{expected}")
	int markDone(@Param("id") Long id, @Param("expected") MintJobStatus expected);

	@Update("UPDATE badge_mint_jobs SET status = 'DEAD', last_error = #{lastError} WHERE id = #{id} AND status = #{expected}")
	int markDead(@Param("id") Long id, @Param("expected") MintJobStatus expected, @Param("lastError") String lastError);

	@Select("SELECT COUNT(*) FROM badge_mint_jobs WHERE status = #{status}")
	int countByStatus(@Param("status") MintJobStatus status);
}
