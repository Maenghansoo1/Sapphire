package com.sapphire.hawe.badge.domain;
import java.time.LocalDateTime;
public record MintJob(Long id, Long userBadgeId, MintJobStatus status, int attempts,
		LocalDateTime nextAttemptAt, String lastError, String txHash, LocalDateTime sentAt) {
	@Override public String toString() { return "MintJob[id=" + id + ", status=" + status + "]"; }
}
