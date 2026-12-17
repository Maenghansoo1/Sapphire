package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.TransientChainException;
import com.sapphire.hawe.global.config.BadgeMintProperties;
import java.math.BigInteger;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Updated only by the issuing worker; request threads read an immutable cached snapshot. */
@Service
public class BadgeBalanceMonitor {
	public record Snapshot(BigInteger lastBalanceWei, LocalDateTime checkedAt, boolean paused) {}
	private static final Logger log = LoggerFactory.getLogger(BadgeBalanceMonitor.class);
	private final BadgeChainClient chain;
	private final BadgeMintProperties settings;
	private volatile Snapshot snapshot = new Snapshot(null, null, false);
	private boolean forceCheck;
	public BadgeBalanceMonitor(BadgeChainClient chain, BadgeMintProperties settings) {
		this.chain = chain;
		this.settings = settings;
	}
	public Snapshot snapshot() { return snapshot; }
	public void refreshIfDue(LocalDateTime now) {
		Snapshot previous = snapshot;
		if (!forceCheck && previous.checkedAt() != null
				&& now.isBefore(previous.checkedAt().plus(settings.balanceCheckInterval()))) return;
		try {
			BigInteger balance = chain.minterBalanceWei();
			boolean paused = previous.paused() ? balance.compareTo(settings.resumeBalanceWei()) < 0
					: balance.compareTo(settings.minBalanceWei()) < 0;
			snapshot = new Snapshot(balance, now, paused);
			forceCheck = false;
			if (paused && !previous.paused()) log.warn("Mint balance low wei={}", balance);
			if (!paused && previous.paused()) log.info("Mint balance recovered wei={}", balance);
		} catch (TransientChainException error) {
			if ("RATE_LIMITED".equals(error.reason())) throw error;
			log.warn("Mint balance check {}", error.reason());
		}
	}
	public void markLow() {
		Snapshot previous = snapshot;
		snapshot = new Snapshot(previous.lastBalanceWei(), previous.checkedAt(), true);
		forceCheck = true;
		if (!previous.paused()) log.warn("Mint balance INSUFFICIENT_FUNDS");
	}
}
