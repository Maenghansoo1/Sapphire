package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.MintJobMapper;
import com.sapphire.hawe.global.config.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BadgeMintSchedulerTests {
	@Test void pausedSchedulerCanFinishShutdown() throws Exception {
		var scheduler = new AsyncConfig().badgeMintScheduler();
		scheduler.initialize();
		try {
			scheduler.stop();
			var future = scheduler.schedule(() -> {}, java.time.Instant.now());
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
			while (scheduler.getActiveCount() == 0 && System.nanoTime() < deadline) Thread.sleep(10);
			assertEquals(1, scheduler.getActiveCount());
			long started = System.nanoTime();
			scheduler.shutdown();
			assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3));
			assertTrue(future.isDone());
		} finally { scheduler.shutdown(); }
	}
	@Test void shutdownDiscardsFutureTicksWithoutWaitingForTheirDeadline() {
		var scheduler = new AsyncConfig().badgeMintScheduler();
		scheduler.initialize();
		var future = scheduler.schedule(() -> fail("Delayed work must not run during shutdown"), java.time.Instant.now().plusSeconds(3600));
		long started = System.nanoTime();
		scheduler.shutdown();
		assertTrue(future.isCancelled());
		assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3));
	}
	@Configuration @EnableScheduling @Import(AsyncConfig.class)
	static class Scheduling {}
	@Test void mintTickDoesNotBlockExistingBadgeSweepScheduler() throws Exception {
		CountDownLatch mintStarted = new CountDownLatch(1), release = new CountDownLatch(1), sweepRan = new CountDownLatch(1);
		AtomicReference<String> mintThread = new AtomicReference<>(), sweepThread = new AtomicReference<>();
		BadgeChainClient chain = mock(BadgeChainClient.class);
		when(chain.enabled()).thenAnswer(call -> {
			mintThread.set(Thread.currentThread().getName()); mintStarted.countDown();
			assertTrue(release.await(5, TimeUnit.SECONDS)); return false;
		});
		BadgeSweepService sweep = mock(BadgeSweepService.class);
		doAnswer(call -> {
			if (mintStarted.getCount() == 0) { sweepThread.set(Thread.currentThread().getName()); sweepRan.countDown(); }
			return null;
		}).when(sweep).sweep(any());
		try (var context = new AnnotationConfigApplicationContext()) {
			TestPropertyValues.of("hawe.chain.worker.initial-delay=1ms", "hawe.chain.worker.poll-interval=1h",
					"hawe.badge.sweep-cron=* * * * * *").applyTo(context);
			context.register(Scheduling.class);
			context.registerBean(BadgeSweepJob.class, () -> new BadgeSweepJob(sweep));
			context.registerBean(ChainBurnWorker.class, () -> mock(ChainBurnWorker.class));
			context.registerBean(BadgeMintWorker.class, () -> new BadgeMintWorker(chain,
					mock(UserChainAccountService.class), mock(MintJobMapper.class), mock(BadgeMintRecorder.class),
					mock(BadgeChainEnableSweeper.class), new BadgeMintProperties(null,null,null,null,null,null,null,null),
					new ChainProperties(false), mock(BadgeBalanceMonitor.class), mock(com.sapphire.hawe.badge.dao.BadgeMapper.class)));
			try {
				context.refresh();
				assertTrue(mintStarted.await(3, TimeUnit.SECONDS));
				assertTrue(sweepRan.await(3, TimeUnit.SECONDS), "Existing schedule must run while mint tick blocks");
				assertTrue(mintThread.get().startsWith("badge-mint-"));
				assertTrue(sweepThread.get().startsWith("scheduling-"));
			} finally { release.countDown(); }
		}
	}
}
