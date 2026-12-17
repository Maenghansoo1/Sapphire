package com.sapphire.hawe.badge.dao;
import com.sapphire.hawe.badge.domain.*;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface BurnJobMapper {
	@ConstructorArgs({@Arg(column="id",javaType=Long.class),@Arg(column="address",javaType=String.class),@Arg(column="attempts",javaType=int.class),@Arg(column="empty_checks",javaType=int.class),@Arg(column="next_attempt_at",javaType=LocalDateTime.class)})
	@Select("SELECT id,address,attempts,empty_checks,next_attempt_at FROM chain_burn_jobs WHERE status='PENDING' AND next_attempt_at <= #{now} ORDER BY next_attempt_at,id LIMIT #{limit}")
	List<BurnJob> findDue(@Param("now") LocalDateTime now,@Param("limit") int limit);
	@Update("UPDATE chain_burn_jobs SET next_attempt_at=#{next},empty_checks=#{empty},attempts=#{attempts},last_error=#{reason} WHERE id=#{id} AND status='PENDING'")
	int markProgress(@Param("id") Long id,@Param("next") LocalDateTime next,@Param("empty") int empty,@Param("attempts") int attempts,@Param("reason") String reason);
	@Update("UPDATE chain_burn_jobs SET status='DONE',last_error=NULL WHERE id=#{id} AND status='PENDING'")
	int markDone(Long id);
	@Update("UPDATE chain_burn_jobs SET status='DEAD',last_error=#{reason} WHERE id=#{id} AND status='PENDING'")
	int markDead(@Param("id") Long id,@Param("reason") String reason);
	@Select("SELECT COUNT(*) FROM chain_burn_jobs WHERE status=#{status}")
	int countByStatus(BurnJobStatus status);
}
