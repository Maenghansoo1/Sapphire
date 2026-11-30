package com.sapphire.hawe.badge.domain;

import java.time.LocalDateTime;

public record UserChainAccount(Long userId, String address, LocalDateTime createdAt) {
	@Override
	public String toString() {
		return "UserChainAccount[address=" + (address == null ? "(unset)" : address.substring(0, Math.min(6, address.length())) + "…") + "]";
	}
}
