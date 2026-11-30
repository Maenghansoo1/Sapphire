package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.MintJobMapper;
import com.sapphire.hawe.badge.dao.BadgeMapper;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.*;
import com.sapphire.hawe.global.time.SeoulTime;
import java.time.LocalDateTime;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@EnableConfigurationProperties(BadgeMintProperties.class)
public class BadgeMintWorker {
	private static final Logger log = LoggerFactory.getLogger(BadgeMintWorker.class);
	private final BadgeChainClient chain;
	private final UserChainAccountService accounts;
	private final MintJobMapper jobs;
	private final BadgeMintRecorder recorder;
	private final BadgeChainEnableSweeper sweeper;
	private final BadgeMintProperties settings;
	private final ChainProperties chainSettings;
	private final BadgeBalanceMonitor monitor;
	private final BadgeMapper badges;
	@org.springframework.beans.factory.annotation.Autowired private ChainBurnWorker burnWorker;
	private volatile LocalDateTime rateLimitedUntil;
	private volatile boolean chainMismatch;
	public LocalDateTime rateLimitedUntil() { return rateLimitedUntil; }
	public boolean chainMismatch() { return chainMismatch; }
	public BadgeMintWorker(BadgeChainClient chain, UserChainAccountService accounts, MintJobMapper jobs,
			BadgeMintRecorder recorder, BadgeChainEnableSweeper sweeper, BadgeMintProperties settings, ChainProperties chainSettings,
			BadgeBalanceMonitor monitor, BadgeMapper badges) {
		this.chain = chain;
		this.accounts = accounts;
		this.jobs = jobs;
		this.recorder = recorder;
		this.sweeper = sweeper;
		this.settings = settings;
		this.chainSettings = chainSettings;
		this.monitor = monitor;
		this.badges = badges;
	}
	@Scheduled(fixedDelayString = "${hawe.chain.worker.poll-interval:15s}",
			initialDelayString = "${hawe.chain.worker.initial-delay:30s}", scheduler = "badgeMintScheduler")
	public void tick() {
		try { processOnce(SeoulTime.now()); }
		catch (RuntimeException error) { log.warn("Mint tick error: {}", error.getClass().getSimpleName()); }
	}
	/** C4 receipt/recovery loops must also use badgeMintScheduler; sends are single-instance serialized. */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public synchronized void processOnce(LocalDateTime now) {
		if (!chain.enabled()) return;
		if (rateLimitedUntil != null && now.isBefore(rateLimitedUntil)) return;
		try { runTick(now); }
		catch (TransientChainException error) {
			if (!"RATE_LIMITED".equals(error.reason())) throw error;
			rateLimitedUntil = now.plus(settings.rateLimitPause());
			log.warn("Mint worker RATE_LIMITED");
		}
	}
	private boolean mismatchBlocked() { return chainMismatch && !settings.reissueMode(); }
	private void runTick(LocalDateTime now) {
		monitor.refreshIfDue(now);
		var deployment = badges.latestConfirmedDeployment();
		boolean mismatch = deployment != null && ((deployment.chainId() != null && !deployment.chainId().equals(chainSettings.chainId()))
				|| (deployment.contractAddress() != null && !deployment.contractAddress().equalsIgnoreCase(chainSettings.contractAddress())));
		if (mismatch && !chainMismatch) log.warn("Mint deployment mismatch chainId={} contract changed", chainSettings.chainId());
		chainMismatch = mismatch;
		sweeper.sweepOnce(now);
		for (var job : jobs.findSent(settings.batchSize())) {
			if (Thread.currentThread().isInterrupted()) return;
			checkReceipt(job, now);
		}
		if (mismatchBlocked()) return;
		if (settings.deadRetryAfter() != null) {
			for (Long id : jobs.findDeadRetryIds(now.minus(settings.deadRetryAfter()), settings.batchSize())) {
				var job = jobs.findTarget(id);
				if (job != null) recorder.retryDead(job, now);
			}
		}
		if (!monitor.snapshot().paused()) for (var job : jobs.findDue(now, settings.batchSize())) {
			if (Thread.currentThread().isInterrupted() || !processPending(job, now)) break;
		}
		if (burnWorker != null) burnWorker.processDue(now);
	}
	private boolean processPending(MintJobTarget job, LocalDateTime now) {
		if (job.badgeStatus() == BadgeStatus.CONFIRMED || job.badgeStatus() == BadgeStatus.FAILED) {
			recorder.finishTerminal(job);
			return true;
		}
		String address;
		try { address = accounts.getOrCreateAddress(job.userId()); }
		catch (RuntimeException error) {
			retry(job, now, "ADDRESS_ERROR");
			return false;
		}
		try {
			var existing = chain.tokenIdOf(address, job.badgeCode());
			if (existing.isPresent()) {
				recorder.confirm(job, existing.get(), null, chainSettings.chainId(), chainSettings.contractAddress(), now);
				return true;
			}
			var sent = chain.sendMint(address, job.badgeCode());
			if (recorder.recordSent(job, sent.txHash(), now, null)) awaitReceipt(job.jobId(), now);
			return true;
		} catch (TransientChainException error) {
			if ("RATE_LIMITED".equals(error.reason())) {
				if (error.possibleTxHash().isPresent()) recorder.recordRateLimitedSent(job, error.possibleTxHash().get(), now);
				throw error;
			}
			if (error.possibleTxHash().isPresent()) {
				recorder.recordSent(job, error.possibleTxHash().get(), now, error.reason());
			} else retry(job, now, error.reason());
			return false;
		} catch (PermanentChainException error) {
			if ("ALREADY_ISSUED".equals(error.reason())) {
				try {
					var token = chain.tokenIdOf(address, job.badgeCode());
					if (token.isPresent()) {
						recorder.confirm(job, token.get(), null, chainSettings.chainId(), chainSettings.contractAddress(), now);
						return true;
					}
				} catch (TransientChainException lookup) {
					retry(job, now, lookup.reason());
					return false;
				} catch (PermanentChainException lookup) {
					recorder.recordDead(job, lookup.reason());
					return true;
				}
				retry(job, now, "ALREADY_ISSUED");
				return false;
			}
			recorder.recordDead(job, error.reason());
			return true;
		}
	}
	private void retry(MintJobTarget job, LocalDateTime now, String reason) {
		if ("RATE_LIMITED".equals(reason)) throw new TransientChainException(reason);
		if ("INSUFFICIENT_FUNDS".equals(reason)) monitor.markLow();
		log.warn("Mint job {} retry {}", job.jobId(), reason);
		recorder.recordRetry(job, now, reason, settings);
	}
	private void awaitReceipt(Long jobId, LocalDateTime tickTime) {
		long start = System.nanoTime();
		do {
			var job = jobs.findTarget(jobId);
			if (job == null || job.jobStatus() != MintJobStatus.SENT
					|| checkReceipt(job, tickTime.plusNanos(System.nanoTime() - start))) return;
			long remaining = settings.confirmWait().toNanos() - (System.nanoTime() - start);
			if (remaining <= 0) return;
			try { Thread.sleep(Duration.ofNanos(Math.min(remaining, settings.receiptPollInterval().toNanos()))); }
			catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
		} while (!Thread.currentThread().isInterrupted());
	}
	private boolean checkReceipt(MintJobTarget job, LocalDateTime now) {
		try {
			var result = chain.receipt(job.txHash());
			if (result.isEmpty()) return recoverStuck(job, now);
			var receipt = result.get();
			if (receipt.status() == TxStatus.SUCCESS && receipt.confirmations() < chainSettings.confirmations()) return false;
			String address = accounts.findAddress(job.userId()).orElse(null);
			if (receipt.status() == TxStatus.SUCCESS && receipt.issuedTokenId() != null
					&& job.badgeCode().equals(receipt.issuedBadgeCode()) && address != null
					&& address.equalsIgnoreCase(receipt.issuedTo())) {
				return recorder.confirm(job, receipt.issuedTokenId(), job.txHash(), chainSettings.chainId(), chainSettings.contractAddress(), now);
			}
			String reason = receipt.status() == TxStatus.REVERTED ? "REVERTED" : "RECEIPT_MISMATCH";
			log.warn("Mint job {} {}", job.jobId(), reason);
			if (address != null) {
				var token = chain.tokenIdOf(address, job.badgeCode());
				if (token.isPresent()) return recorder.confirm(job, token.get(), job.txHash(), chainSettings.chainId(), chainSettings.contractAddress(), now);
			}
			return recorder.recordDead(job, reason);
		} catch (TransientChainException error) {
			if ("RATE_LIMITED".equals(error.reason())) throw error;
			log.warn("Mint job {} receipt {}", job.jobId(), error.reason());
			return false;
		} catch (PermanentChainException error) {
			return recorder.recordDead(job, error.reason());
		}
	}
	private boolean recoverStuck(MintJobTarget job, LocalDateTime now) {
		if (job.sentAt() == null || job.sentAt().isAfter(now.minus(settings.stuckAfter()))) return false;
		String address = accounts.findAddress(job.userId()).orElse(null);
		if (address != null) {
			var token = chain.tokenIdOf(address, job.badgeCode());
			if (token.isPresent()) return recorder.confirm(job, token.get(), job.txHash(), chainSettings.chainId(), chainSettings.contractAddress(), now);
		}
		if (mismatchBlocked()) return false;
		// Retry uses a new pending nonce, not same-nonce fee replacement. A late original mint
		// makes the retry revert AlreadyIssued; reconciliation converges, but a stuck mempool nonce can still block it.
		return recorder.recoverStuck(job, now, settings.maxAttempts());
	}
}
