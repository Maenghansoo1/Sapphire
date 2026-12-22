package com.sapphire.hawe.badge.domain;
import java.time.LocalDateTime;
public record MintJobTarget(Long jobId, Long userBadgeId, Long userId, String badgeCode,
		BadgeStatus badgeStatus, MintJobStatus jobStatus, int attempts, String txHash, LocalDateTime sentAt) {
	@Override public String toString() { return "MintJobTarget[jobId=" + jobId + ", status=" + jobStatus + "]"; }
}
