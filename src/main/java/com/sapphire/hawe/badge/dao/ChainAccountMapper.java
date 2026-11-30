package com.sapphire.hawe.badge.dao;

import com.sapphire.hawe.badge.domain.UserChainAccount;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ChainAccountMapper {
	@ConstructorArgs({
		@Arg(column = "user_id", javaType = Long.class),
		@Arg(column = "address", javaType = String.class),
		@Arg(column = "created_at", javaType = LocalDateTime.class)
	})
	@Select("SELECT user_id, address, created_at FROM user_chain_accounts WHERE user_id = #{userId}")
	UserChainAccount findByUserId(@Param("userId") Long userId);

	@Insert("INSERT INTO user_chain_accounts (user_id, address) VALUES (#{userId}, #{address})")
	int insert(@Param("userId") Long userId, @Param("address") String address);

	@Delete("DELETE FROM user_chain_accounts WHERE user_id = #{userId}")
	int deleteByUserId(@Param("userId") Long userId);
}
