package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.BadgeMapper;
import com.sapphire.hawe.global.config.BadgeMintProperties;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;

@Service
public class BadgeChainEnableSweeper {
	private final BadgeMapper badges;
	private final BadgeMintRecorder recorder;
	private final BadgeMintProperties settings;
	public BadgeChainEnableSweeper(BadgeMapper badges, BadgeMintRecorder recorder, BadgeMintProperties settings) {
		this.badges = badges;
		this.recorder = recorder;
		this.settings = settings;
	}
	/** Invoked only by the enabled worker on badgeMintScheduler. */
	public void sweepOnce(LocalDateTime now) {
		for (Long id : badges.findOffchainIds(settings.sweepBatchSize())) recorder.promote(id, now);
	}
}
