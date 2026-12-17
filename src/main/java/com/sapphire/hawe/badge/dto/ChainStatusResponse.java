package com.sapphire.hawe.badge.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record ChainStatusResponse(boolean enabled, boolean usable, Long chainId, String contractAddress,
		String minterBalanceWei, LocalDateTime balanceCheckedAt, boolean paused, LocalDateTime rateLimitedUntil,
		boolean chainMismatch, boolean reissueMode, Map<String, Integer> jobs, long oldestPendingAgeSeconds,
		long oldestSentAgeSeconds, List<ErrorCount> lastErrorCodes, Map<String,Integer> burnJobs) {
	public record ErrorCount(String code, long count) {}
}
