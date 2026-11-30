package com.sapphire.hawe.badge.service;
import com.sapphire.hawe.badge.dao.BurnJobMapper;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.BadgeMintProperties;
import java.time.*;
import org.springframework.stereotype.Service;
import org.slf4j.*;
@Service
public class ChainBurnWorker {
	private static final Logger log = LoggerFactory.getLogger(ChainBurnWorker.class);
	private final BadgeChainClient chain;
	private final BurnJobMapper jobs;
	private final BadgeMintProperties settings;
	private final BadgeBalanceMonitor monitor;
	public ChainBurnWorker(BadgeChainClient chain, BurnJobMapper jobs, BadgeMintProperties settings, BadgeBalanceMonitor monitor) {
		this.chain=chain; this.jobs=jobs; this.settings=settings; this.monitor=monitor;
	}
	// Invoked only within the mint worker's serialized, nontransactional tick.
	public void processDue(LocalDateTime now) {
		for (var job : jobs.findDue(now,settings.batchSize())) {
			if (Thread.currentThread().isInterrupted()) return;
			try {
				var tokens=chain.tokensOf(job.address());
				if (tokens.isEmpty()) {
					if (job.emptyChecks()+1 >= settings.requiredEmptyChecks()) jobs.markDone(job.id());
					else jobs.markProgress(job.id(),now.plus(settings.burnRecheckDelay()),job.emptyChecks()+1,job.attempts(),null);
					continue;
				}
				if (monitor.snapshot().paused()) continue;
				for (var token : tokens) {
					try { waitReceipt(chain.sendBurn(token).txHash()); }
					catch (PermanentChainException error) { if (!"NONEXISTENT_TOKEN".equals(error.reason())) throw error; }
				}
				jobs.markProgress(job.id(),now.plus(settings.burnResendDelay()),0,job.attempts(),null);
			} catch (TransientChainException error) {
				if ("RATE_LIMITED".equals(error.reason())) throw error;
				if ("INSUFFICIENT_FUNDS".equals(error.reason())) monitor.markLow();
				int attempts=job.attempts()+1;
				jobs.markProgress(job.id(),now.plus(settings.delay(attempts)),job.emptyChecks(),attempts,safe(error.reason()));
				if (attempts >= settings.maxAttempts()) dead(job,error.reason());
				return;
			} catch (PermanentChainException error) { dead(job,error.reason()); }
		}
	}
	private void dead(BurnJob job,String reason) { jobs.markDead(job.id(),safe(reason)); log.warn("Burn job {} DEAD {}",job.id(),safe(reason)); }
	private String safe(String reason) { return reason != null && reason.matches("[A-Z_]+") ? reason : "WORKER_ERROR"; }
	private void waitReceipt(String hash) {
		long start=System.nanoTime();
		do {
			if (chain.receipt(hash).isPresent()) return;
			long left=settings.confirmWait().toNanos()-(System.nanoTime()-start);
			if (left<=0) return;
			try { Thread.sleep(Duration.ofNanos(Math.min(left,settings.receiptPollInterval().toNanos()))); }
			catch (InterruptedException error) { Thread.currentThread().interrupt(); return; }
		} while (!Thread.currentThread().isInterrupted());
	}
}
