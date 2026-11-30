package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.*;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.BadgeMintProperties;
import java.math.BigInteger;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

@Service
public class BadgeMintRecorder {
	@Transactional
	public boolean recoverStuck(MintJobTarget job, LocalDateTime now, int maxAttempts) {
		int attempts = job.attempts() + 1;
		if (jobs.markStuckRetry(job.jobId(), attempts, now, "STUCK") == 0) return missed(job);
		if (attempts >= maxAttempts) {
			jobs.markDead(job.jobId(), MintJobStatus.PENDING, "STUCK");
			return paired(badges.markFailed(job.userBadgeId()), job);
		}
		return paired(badges.revertMinting(job.userBadgeId()), job);
	}
	@Transactional
	public boolean retryDead(MintJobTarget job, LocalDateTime now) {
		if (jobs.markDeadRetry(job.jobId(), now) == 0) return missed(job);
		return paired(badges.reviveFailed(job.userBadgeId()), job);
	}
	@Transactional
	public boolean recordRateLimitedSent(MintJobTarget job, String hash, LocalDateTime now) {
		if (jobs.markRateLimitedSent(job.jobId(), hash, now) == 0) return missed(job);
		return paired(badges.markMinting(job.userBadgeId(), hash), job);
	}
	private static final Logger log = LoggerFactory.getLogger(BadgeMintRecorder.class);
	private final BadgeMapper badges;
	private final MintJobMapper jobs;
	public BadgeMintRecorder(BadgeMapper badges, MintJobMapper jobs) {
		this.badges = badges;
		this.jobs = jobs;
	}
	@Transactional
	public boolean recordSent(MintJobTarget job, String hash, LocalDateTime now, String reason) {
		if (jobs.markSent(job.jobId(), hash, now, reason(reason)) == 0) return missed(job);
		return paired(badges.markMinting(job.userBadgeId(), hash), job);
	}
	@Transactional
	public void recordRetry(MintJobTarget job, LocalDateTime now, String reason, BadgeMintProperties settings) {
		int attempts = job.attempts() + 1;
		if (jobs.markRetry(job.jobId(), attempts, now.plus(settings.delay(attempts)), reason(reason)) == 0) {
			missed(job);
			return;
		}
		if (attempts >= settings.maxAttempts()) {
			jobs.markDead(job.jobId(), MintJobStatus.PENDING, reason(reason));
			paired(badges.markFailed(job.userBadgeId()), job);
		}
	}
	@Transactional
	public boolean recordDead(MintJobTarget job, String reason) {
		if (jobs.markDead(job.jobId(), job.jobStatus(), reason(reason)) == 0) return missed(job);
		return paired(badges.markFailed(job.userBadgeId()), job);
	}
	@Transactional
	public boolean confirm(MintJobTarget job, BigInteger token, String hash, Long chainId, String contractAddress, LocalDateTime now) {
		if (jobs.markDone(job.jobId(), job.jobStatus()) == 0) return missed(job);
		if (!paired(badges.markConfirmed(job.userBadgeId(), token.toString(), hash, chainId, now), job)) return false;
		return paired(badges.recordContract(job.userBadgeId(), contractAddress), job);
	}
	@Transactional
	public void finishTerminal(MintJobTarget job) {
		if (job.badgeStatus() == BadgeStatus.CONFIRMED) jobs.markDone(job.jobId(), job.jobStatus());
		else if (job.badgeStatus() == BadgeStatus.FAILED) jobs.markDead(job.jobId(), job.jobStatus(), "BADGE_FAILED");
	}
	@Transactional
	public void promote(Long badgeId, LocalDateTime now) {
		if (badges.promoteOffchain(badgeId) == 1) jobs.insertIgnore(badgeId, now);
	}
	private boolean paired(int changed, MintJobTarget job) {
		if (changed == 1) return true;
		TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
		return missed(job);
	}
	private boolean missed(MintJobTarget job) {
		log.debug("Mint job {} CAS unchanged", job.jobId());
		return false;
	}
	private String reason(String value) {
		return value == null ? null : value.length() <= 500 && value.matches("[A-Z_]+") ? value : "WORKER_ERROR";
	}
}
