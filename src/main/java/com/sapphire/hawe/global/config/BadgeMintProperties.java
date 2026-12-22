package com.sapphire.hawe.global.config;

import java.time.Duration;
import java.math.BigInteger;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties("hawe.chain.worker")
public record BadgeMintProperties(Duration pollInterval, Duration initialDelay, Integer batchSize,
		Integer maxAttempts, List<Duration> backoff, Duration confirmWait,
		Duration receiptPollInterval, Integer sweepBatchSize, Duration stuckAfter, Duration rateLimitPause,
		Duration balanceCheckInterval, BigInteger minBalanceWei, BigInteger resumeBalanceWei,
		Duration deadRetryAfter, Boolean reissueMode, Duration burnStartDelay, Duration burnRecheckDelay,
		Duration burnResendDelay, Integer requiredEmptyChecks) {
	@ConstructorBinding
	public BadgeMintProperties {
		pollInterval = pollInterval == null ? Duration.ofSeconds(15) : pollInterval;
		initialDelay = initialDelay == null ? Duration.ofSeconds(30) : initialDelay;
		batchSize = batchSize == null ? 10 : batchSize;
		maxAttempts = maxAttempts == null ? 8 : maxAttempts;
		backoff = backoff == null ? List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
				Duration.ofMinutes(10), Duration.ofHours(1)) : List.copyOf(backoff);
		confirmWait = confirmWait == null ? Duration.ofSeconds(30) : confirmWait;
		receiptPollInterval = receiptPollInterval == null ? Duration.ofSeconds(2) : receiptPollInterval;
		sweepBatchSize = sweepBatchSize == null ? 200 : sweepBatchSize;
		stuckAfter = stuckAfter == null ? Duration.ofMinutes(10) : stuckAfter;
		rateLimitPause = rateLimitPause == null ? Duration.ofSeconds(60) : rateLimitPause;
		balanceCheckInterval = balanceCheckInterval == null ? Duration.ofMinutes(5) : balanceCheckInterval;
		minBalanceWei = minBalanceWei == null ? BigInteger.TEN.pow(15) : minBalanceWei;
		resumeBalanceWei = resumeBalanceWei == null ? BigInteger.TWO.multiply(BigInteger.TEN.pow(15)) : resumeBalanceWei;
		reissueMode = reissueMode == null ? false : reissueMode;
		burnStartDelay = burnStartDelay == null ? Duration.ofMinutes(10) : burnStartDelay;
		burnRecheckDelay = burnRecheckDelay == null ? Duration.ofMinutes(10) : burnRecheckDelay;
		burnResendDelay = burnResendDelay == null ? Duration.ofMinutes(1) : burnResendDelay;
		requiredEmptyChecks = requiredEmptyChecks == null ? 2 : requiredEmptyChecks;
		if (burnStartDelay.isNegative() || !positive(burnRecheckDelay) || !positive(burnResendDelay) || requiredEmptyChecks < 1)
			throw new IllegalArgumentException("Invalid burn settings");
		if (!positive(stuckAfter) || !positive(rateLimitPause) || !positive(balanceCheckInterval)
				|| minBalanceWei.signum() < 0 || resumeBalanceWei.compareTo(minBalanceWei) <= 0
				|| (deadRetryAfter != null && !positive(deadRetryAfter)))
			throw new IllegalArgumentException("Invalid hawe.chain.worker recovery settings");
		if (!positive(pollInterval) || !positive(initialDelay) || batchSize < 1 || maxAttempts < 1
				|| backoff.isEmpty() || backoff.stream().anyMatch(d -> !positive(d))
				|| confirmWait.isNegative() || !positive(receiptPollInterval) || sweepBatchSize < 1)
			throw new IllegalArgumentException("Invalid hawe.chain.worker settings");
	}
	public BadgeMintProperties(Duration pollInterval, Duration initialDelay, Integer batchSize, Integer maxAttempts,
			List<Duration> backoff, Duration confirmWait, Duration receiptPollInterval, Integer sweepBatchSize) {
		this(pollInterval, initialDelay, batchSize, maxAttempts, backoff, confirmWait, receiptPollInterval,
				sweepBatchSize, null, null, null, null, null, null, null);
	}
	public BadgeMintProperties(Duration pollInterval, Duration initialDelay, Integer batchSize, Integer maxAttempts,
			List<Duration> backoff, Duration confirmWait, Duration receiptPollInterval, Integer sweepBatchSize,
			Duration stuckAfter, Duration rateLimitPause, Duration balanceCheckInterval, BigInteger minBalanceWei,
			BigInteger resumeBalanceWei, Duration deadRetryAfter, Boolean reissueMode) {
		this(pollInterval,initialDelay,batchSize,maxAttempts,backoff,confirmWait,receiptPollInterval,sweepBatchSize,
			stuckAfter,rateLimitPause,balanceCheckInterval,minBalanceWei,resumeBalanceWei,deadRetryAfter,reissueMode,null,null,null,null);
	}
	private static boolean positive(Duration d) { return d != null && !d.isNegative() && !d.isZero(); }
	public Duration delay(int attempt) { return backoff.get(Math.min(Math.max(attempt - 1, 0), backoff.size() - 1)); }
}
