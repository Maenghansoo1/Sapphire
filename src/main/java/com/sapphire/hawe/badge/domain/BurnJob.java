package com.sapphire.hawe.badge.domain;
import java.time.LocalDateTime;
public record BurnJob(Long id, String address, int attempts, int emptyChecks, LocalDateTime nextAttemptAt) {
	@Override public String toString() { return "BurnJob[id=" + id + ", address=" + address.substring(0,6) + "?]"; }
}
