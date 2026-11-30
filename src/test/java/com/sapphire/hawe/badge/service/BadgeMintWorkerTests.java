package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.*;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.*;
import com.sapphire.hawe.global.time.SeoulTime;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"hawe.chain.enabled=true", "hawe.chain.chain-id=31337", "hawe.chain.confirmations=2",
		"hawe.chain.worker.initial-delay=1h", "hawe.chain.worker.poll-interval=1h",
		"hawe.chain.worker.confirm-wait=0s", "hawe.chain.worker.max-attempts=2", "hawe.chain.worker.sweep-batch-size=2",
		"spring.datasource.hikari.maximum-pool-size=3", "spring.datasource.hikari.minimum-idle=1"})
@Import(BadgeMintWorkerTests.Config.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BadgeMintWorkerTests {
	@TestConfiguration static class Config {
		@Bean @Primary ProbeChain probeChain() { return new ProbeChain(); }
	}
	/** Entry counter sits outside the synchronized fake, so it detects overlapping send attempts. */
	static class ProbeChain implements BadgeChainClient {
		FakeBadgeChainClient fake;
		AtomicInteger active = new AtomicInteger(), overlaps = new AtomicInteger(), calls = new AtomicInteger();
		List<String> order = new CopyOnWriteArrayList<>();
		boolean alreadyRace, missingLog, wrongLog, revertedLog, hideToken, receiptUnavailable, autoMine = true;
		void reset() {
			fake = new FakeBadgeChainClient(); active.set(0); overlaps.set(0); calls.set(0); order.clear();
			alreadyRace = missingLog = wrongLog = revertedLog = hideToken = receiptUnavailable = false; autoMine = true;
		}
		void rpc() { assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "RPC inside DB transaction"); calls.incrementAndGet(); }
		public boolean enabled() { return fake.enabled(); }
		public String minterAddress() { return fake.minterAddress(); }
		public BigInteger minterBalanceWei() { rpc(); return fake.minterBalanceWei(); }
		public long latestBlock() { rpc(); return fake.latestBlock(); }
		public boolean hasBadge(String a, String c) { rpc(); return fake.hasBadge(a, c); }
		public List<BigInteger> tokensOf(String a) { rpc(); return fake.tokensOf(a); }
		public Optional<BigInteger> tokenIdOf(String a, String c) { rpc(); return hideToken ? Optional.empty() : fake.tokenIdOf(a, c); }
		public SentTx sendBurn(BigInteger id) { rpc(); return fake.sendBurn(id); }
		public SentTx sendMint(String a, String c) {
			rpc();
			if (active.incrementAndGet() > 1) overlaps.incrementAndGet();
			try {
				try { Thread.sleep(20); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
				order.add(c);
				SentTx sent = fake.sendMint(a, c);
				if (autoMine) fake.mineBlocks(1);
				if (alreadyRace) { alreadyRace = false; throw new PermanentChainException("ALREADY_ISSUED"); }
				return sent;
			} finally { active.decrementAndGet(); }
		}
		public Optional<TxReceipt> receipt(String hash) {
			rpc();
			if (receiptUnavailable) throw new TransientChainException("RPC_UNAVAILABLE");
			return fake.receipt(hash).map(r -> new TxReceipt(revertedLog ? TxStatus.REVERTED : r.status(),
					r.blockNumber(), r.confirmations(), missingLog ? null : r.issuedTokenId(),
					wrongLog ? "0x" + "9".repeat(40) : r.issuedTo(), r.issuedBadgeCode(), null));
		}
	}
	@Autowired BadgeAwardService award;
	@Autowired BadgeMintWorker worker;
	@Autowired BadgeMintRecorder recorder;
	@Autowired BadgeChainEnableSweeper sweeper;
	@Autowired MintJobMapper jobs;
	@MockitoSpyBean BadgeMapper badges;
	@MockitoSpyBean UserChainAccountService accounts;
	@Autowired ChainAccountMapper accountMapper;
	@Autowired ProbeChain chain;
	@Autowired JdbcTemplate jdbc;
	@Autowired PlatformTransactionManager transactions;
	@Autowired BadgeMintProperties settings;
	@Autowired ChainProperties chainSettings;
	@Autowired BadgeBalanceMonitor monitor;
	final List<Long> users = new ArrayList<>();
	LocalDateTime now;

	@BeforeEach void setup() {
		chain.reset();
		org.springframework.test.util.ReflectionTestUtils.setField(monitor, "snapshot", new BadgeBalanceMonitor.Snapshot(null, null, false));
		org.springframework.test.util.ReflectionTestUtils.setField(monitor, "forceCheck", false);
		doReturn(null).when(badges).latestConfirmedDeployment();
		now = SeoulTime.now().withNano(0).plusSeconds(1);
		// Never sweep pre-existing local DB users during an integration test.
		doAnswer(call -> {
			List<Long> ids = new ArrayList<>();
			for (Long user : users) ids.addAll(jdbc.queryForList(
					"SELECT id FROM user_badges WHERE user_id = ? AND status = 'ISSUED_OFFCHAIN'", Long.class, user));
			return ids.stream().sorted().limit((int) call.getArgument(0)).toList();
		}).when(badges).findOffchainIds(anyInt());
	}
	@AfterEach void cleanup() {
		for (Long user : users) {
			jdbc.update("DELETE j FROM badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id WHERE b.user_id=?", user);
			accountMapper.deleteByUserId(user);
			jdbc.update("DELETE FROM user_badges WHERE user_id=?", user);
			jdbc.update("DELETE FROM users WHERE id=?", user);
		}
	}
	Long user() {
		String email = UUID.randomUUID() + "@test.com";
		jdbc.update("INSERT INTO users (nickname,email,password_hash,terms_agreed_at,privacy_agreed_at) VALUES ('mint-test',?,'unused',NOW(),NOW())", email);
		Long user = jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
		users.add(user); return user;
	}
	Long awarded(Long user, String code) {
		assertTrue(award.award(user, code, now.minusDays(1)));
		return badges.findIdByUserIdAndCode(user, code);
	}
	MintJobTarget target(Long badge) {
		return jobs.findTarget(jdbc.queryForObject("SELECT id FROM badge_mint_jobs WHERE user_badge_id=?", Long.class, badge));
	}
	void state(Long badge, MintJobStatus job, BadgeStatus status) {
		assertEquals(job, target(badge).jobStatus()); assertEquals(status, target(badge).badgeStatus());
	}
	@Test void awardIsAtomicAndNetworkFreeThenNormalMintConfirms() {
		Long user = user(), badge = awarded(user, "FIRST_SUBMISSION");
		assertFalse(award.award(user, "FIRST_SUBMISSION", now));
		assertEquals(0, chain.calls.get());
		state(badge, MintJobStatus.PENDING, BadgeStatus.EARNED);
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			awarded(user, "STREAK_7"); tx.setRollbackOnly();
		});
		assertNull(badges.findIdByUserIdAndCode(user, "STREAK_7"));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM badge_mint_jobs WHERE user_badge_id=?", Integer.class, badge));
		worker.processOnce(now);
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
		var row = badges.findByUserIdAndCode(user, "FIRST_SUBMISSION");
		assertEquals("1", row.tokenId()); assertEquals(31337, row.chainId()); assertNotNull(row.confirmedAt());
		assertEquals(chain.fake.sentTransactions().getFirst().txHash(), row.txHash());
		assertEquals(1, target(badge).attempts());
		assertNotNull(jdbc.queryForObject("SELECT sent_at FROM badge_mint_jobs WHERE user_badge_id=?", LocalDateTime.class, badge));
	}
	@Test void preexistingChainStateRecoversCrashWithoutResending() {
		Long user = user(), badge = awarded(user, "FIRST_SUBMISSION");
		chain.fake.sendMint(accounts.getOrCreateAddress(user), "FIRST_SUBMISSION");
		worker.processOnce(now);
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
		assertTrue(chain.order.isEmpty());
	}
	@Test void transientBackoffStopsBatchThenRecoversAndDoesNotLeak(CapturedOutput output) {
		Long user = user(), first = awarded(user, "FIRST_SUBMISSION"), second = awarded(user, "STREAK_7");
		chain.fake.failNext(1, new TransientChainException("RPC_UNAVAILABLE"));
		worker.processOnce(now);
		state(first, MintJobStatus.PENDING, BadgeStatus.EARNED);
		assertEquals(1, target(first).attempts()); assertEquals(0, target(second).attempts());
		assertEquals(now.plusSeconds(30), jdbc.queryForObject("SELECT next_attempt_at FROM badge_mint_jobs WHERE user_badge_id=?", LocalDateTime.class, first));
		assertEquals("RPC_UNAVAILABLE", jdbc.queryForObject("SELECT last_error FROM badge_mint_jobs WHERE user_badge_id=?", String.class, first));
		String address = accounts.findAddress(user).orElseThrow();
		assertFalse(output.getAll().contains(address));
		assertFalse(output.getAll().contains("userId=" + user));
		worker.processOnce(now.plusSeconds(31));
		state(first, MintJobStatus.DONE, BadgeStatus.CONFIRMED); state(second, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
	}
	@Test void retryLimitAndPermanentFailuresEndJobs() {
		Long user = user(), first = awarded(user, "FIRST_SUBMISSION");
		chain.fake.failNext(2, new TransientChainException("RPC_UNAVAILABLE"));
		worker.processOnce(now); worker.processOnce(now.plusSeconds(31));
		state(first, MintJobStatus.DEAD, BadgeStatus.FAILED); assertEquals(2, target(first).attempts());
		Long second = awarded(user, "STREAK_7");
		chain.fake.failNext(1, new PermanentChainException("NOT_MINTER"));
		worker.processOnce(now);
		state(second, MintJobStatus.DEAD, BadgeStatus.FAILED);
	}
	@Test void alreadyIssuedRaceResolvesWithoutFailure() {
		Long badge = awarded(user(), "FIRST_SUBMISSION");
		chain.alreadyRace = true; worker.processOnce(now);
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
	}
	@Test void lostResponseAndRestartOnlyCheckReceipt() {
		Long badge = awarded(user(), "FIRST_SUBMISSION");
		chain.fake.loseNextResponse(); worker.processOnce(now);
		state(badge, MintJobStatus.SENT, BadgeStatus.MINTING);
		assertEquals(chain.fake.sentTransactions().getFirst().txHash(), target(badge).txHash());
		chain.fake.mineBlocks(1);
		var restarted = new BadgeMintWorker(chain, accounts, jobs, recorder, sweeper, settings, chainSettings,
				new BadgeBalanceMonitor(chain, settings), badges);
		restarted.processOnce(now.plusSeconds(1));
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED); assertEquals(1, chain.order.size());
	}
	@Test void delayedReceiptsAndConfirmationsWaitWithoutRetrying() {
		Long badge = awarded(user(), "FIRST_SUBMISSION");
		chain.autoMine = false; chain.fake.delayReceipts(2); worker.processOnce(now);
		state(badge, MintJobStatus.SENT, BadgeStatus.MINTING);
		worker.processOnce(now.plusSeconds(1)); assertEquals(1, target(badge).attempts());
		chain.fake.mineBlocks(2); worker.processOnce(now.plusSeconds(2));
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
		Long second = awarded(user(), "STREAK_7");
		chain.fake.delayReceipts(0); worker.processOnce(now);
		state(second, MintJobStatus.SENT, BadgeStatus.MINTING);
		chain.receiptUnavailable = true; worker.processOnce(now.plusSeconds(1));
		assertEquals(1, target(second).attempts());
		chain.receiptUnavailable = false; chain.fake.mineBlocks(1); worker.processOnce(now.plusSeconds(2));
		state(second, MintJobStatus.DONE, BadgeStatus.CONFIRMED); assertEquals(2, chain.order.size());
	}
	@Test void revertedAndMissingOrWrongLogsReconcileAgainstChain(CapturedOutput output) {
		Long user = user(), reverted = awarded(user, "FIRST_SUBMISSION");
		chain.fake.revertNext(); worker.processOnce(now);
		state(reverted, MintJobStatus.DEAD, BadgeStatus.FAILED);
		Long existing = awarded(user, "STREAK_7");
		chain.revertedLog = true; worker.processOnce(now);
		state(existing, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
		chain.revertedLog = false; chain.missingLog = true;
		Long missing = awarded(user, "STREAK_30"); worker.processOnce(now);
		state(missing, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
		chain.missingLog = false; chain.wrongLog = true; chain.hideToken = true;
		Long mismatch = awarded(user, "SUBMISSIONS_10"); worker.processOnce(now);
		state(mismatch, MintJobStatus.DEAD, BadgeStatus.FAILED);
		assertEquals("RECEIPT_MISMATCH", jdbc.queryForObject("SELECT last_error FROM badge_mint_jobs WHERE user_badge_id=?", String.class, mismatch));
		assertFalse(output.getAll().contains(accounts.findAddress(user).orElseThrow()));
	}
	@Test void simultaneousTicksSerializeSendsInJobOrder() throws Exception {
		Long user = user();
		List<String> codes = List.of("FIRST_SUBMISSION", "STREAK_7", "STREAK_30");
		for (String code : codes) awarded(user, code);
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			Callable<Void> tick = () -> { start.await(); worker.processOnce(now); return null; };
			var first = executor.submit(tick); var second = executor.submit(tick); start.countDown();
			first.get(20, TimeUnit.SECONDS); second.get(20, TimeUnit.SECONDS);
		}
		assertEquals(0, chain.overlaps.get()); assertEquals(codes, chain.order);
	}
	@Test void disabledWorkerDoesNothingThenSweepsOnlyConfiguredBatch() {
		Long user = user();
		var off = new BadgeAwardService(badges, new ChainProperties(false), jobs);
		for (String code : List.of("FIRST_SUBMISSION", "STREAK_7", "STREAK_30")) assertTrue(off.award(user, code, now));
		assertEquals(0, chain.calls.get());
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id WHERE b.user_id=?", Integer.class, user));
		chain.fake.setEnabled(false); worker.processOnce(now); assertEquals(0, chain.calls.get());
		chain.fake.setEnabled(true); worker.processOnce(now);
		assertEquals(2, chain.order.size());
		assertEquals(1, badges.findByUserId(user).stream().filter(b -> b.status() == BadgeStatus.ISSUED_OFFCHAIN).count());
		worker.processOnce(now); assertEquals(3, chain.order.size());
	}
	@Test void recorderCasDoesNotOverwriteTerminalResults() {
		Long badge = awarded(user(), "FIRST_SUBMISSION"); var stale = target(badge);
		worker.processOnce(now);
		assertFalse(recorder.recordSent(stale, "0x" + "1".repeat(64), now, null));
		assertFalse(recorder.recordDead(stale, "NOT_MINTER"));
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
	}
	@Test void addressErrorsBackOffAndPendingTerminalBadgesOnlyCleanUpJobs() {
		Long user = user(), badge = awarded(user, "FIRST_SUBMISSION");
		doThrow(new IllegalStateException("private data must not be logged")).when(accounts).getOrCreateAddress(user);
		worker.processOnce(now);
		assertEquals(1, chain.calls.get()); assertEquals(1, target(badge).attempts());
		assertEquals("ADDRESS_ERROR", jdbc.queryForObject("SELECT last_error FROM badge_mint_jobs WHERE user_badge_id=?", String.class, badge));
		jdbc.update("UPDATE user_badges SET status='FAILED' WHERE id=?", badge);
		worker.processOnce(now.plusSeconds(31)); state(badge, MintJobStatus.DEAD, BadgeStatus.FAILED);
		Long confirmed = awarded(user, "STREAK_7");
		jdbc.update("UPDATE user_badges SET status='CONFIRMED' WHERE id=?", confirmed);
		worker.processOnce(now); state(confirmed, MintJobStatus.DONE, BadgeStatus.CONFIRMED);
		assertEquals(1, chain.calls.get());
	}
	@Test void alreadyIssuedWithoutLookupBacksOffAndWorkerSuspendsCallerTransaction() {
		Long badge = awarded(user(), "FIRST_SUBMISSION");
		chain.alreadyRace = true; chain.hideToken = true;
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
			worker.processOnce(now);
			assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
		});
		state(badge, MintJobStatus.PENDING, BadgeStatus.EARNED); assertEquals(1, target(badge).attempts());
		chain.hideToken = false; worker.processOnce(now.plusSeconds(31));
		state(badge, MintJobStatus.DONE, BadgeStatus.CONFIRMED); assertEquals(1, chain.order.size());
	}
	@Test void pairedRecorderRollsBackJobWhenBadgeCasFails() {
		Long badge = awarded(user(), "FIRST_SUBMISSION"); var stale = target(badge);
		jdbc.update("UPDATE user_badges SET status='FAILED' WHERE id=?", badge);
		assertFalse(recorder.recordSent(stale, "0x" + "1".repeat(64), now, null));
		state(badge, MintJobStatus.PENDING, BadgeStatus.FAILED); assertEquals(0, target(badge).attempts());
	}
}
