package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.MintJobMapper;
import com.sapphire.hawe.badge.domain.MintJobStatus;
import com.sapphire.hawe.badge.dto.ChainStatusResponse;
import com.sapphire.hawe.global.config.*;
import com.sapphire.hawe.global.time.SeoulTime;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import org.springframework.stereotype.Service;

@Service
public class BadgeChainStatusService {
	@org.springframework.beans.factory.annotation.Autowired private com.sapphire.hawe.badge.dao.BurnJobMapper burns;
	private final BadgeChainClient chain;
	private final ChainProperties chainSettings;
	private final BadgeMintProperties settings;
	private final BadgeBalanceMonitor monitor;
	private final BadgeMintWorker worker;
	private final MintJobMapper jobs;
	public BadgeChainStatusService(BadgeChainClient chain, ChainProperties chainSettings, BadgeMintProperties settings,
			BadgeBalanceMonitor monitor, BadgeMintWorker worker, MintJobMapper jobs) {
		this.chain = chain; this.chainSettings = chainSettings; this.settings = settings;
		this.monitor = monitor; this.worker = worker; this.jobs = jobs;
	}
	/** Only local enabled/config checks, cached monitor state, and DB aggregation; never RPC. */
	public ChainStatusResponse status() {
		var snapshot = monitor.snapshot();
		var counts = new LinkedHashMap<String, Integer>();
		for (var status : MintJobStatus.values()) counts.put(status.name(), jobs.countByStatus(status));
		LocalDateTime now = SeoulTime.now();
		return new ChainStatusResponse(chain.enabled(), chainSettings.usable(), chainSettings.chainId(), chainSettings.contractAddress(),
				snapshot.lastBalanceWei() == null ? null : snapshot.lastBalanceWei().toString(), snapshot.checkedAt(), snapshot.paused(),
				worker.rateLimitedUntil(), worker.chainMismatch(), settings.reissueMode(), counts,
				age(jobs.oldestPending(), now), age(jobs.oldestSent(), now), jobs.lastErrorCodes(), burnCounts());
	}
	private java.util.Map<String,Integer> burnCounts() {
		var counts=new LinkedHashMap<String,Integer>();
		for (var status:com.sapphire.hawe.badge.domain.BurnJobStatus.values()) counts.put(status.name(),burns.countByStatus(status));
		return counts;
	}
	private long age(LocalDateTime since, LocalDateTime now) {
		return since == null ? 0 : Math.max(0, ChronoUnit.SECONDS.between(since, now));
	}
}
