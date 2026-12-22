package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.*;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.*;
import com.sapphire.hawe.global.time.SeoulTime;
import com.sapphire.hawe.global.security.JwtTokenProvider;
import com.sapphire.hawe.group.service.GroupService;
import com.sapphire.hawe.group.dto.*;
import java.math.BigInteger;
import java.time.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.*;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"hawe.chain.enabled=true","hawe.chain.chain-id=31337",
	"hawe.chain.contract-address=0x1111111111111111111111111111111111111111",
	"hawe.chain.rpc-url=http://127.0.0.1:1","hawe.chain.confirmations=2",
	"hawe.chain.worker.initial-delay=1h","hawe.chain.worker.poll-interval=1h","hawe.chain.worker.confirm-wait=0s",
	"hawe.chain.worker.max-attempts=4","hawe.chain.worker.sweep-batch-size=2",
	"spring.datasource.hikari.maximum-pool-size=4","spring.datasource.hikari.minimum-idle=1",
	"hawe.admin.token=recovery-admin"})
@AutoConfigureMockMvc
@Import(BadgeRecoveryTests.Config.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class BadgeRecoveryTests {
	@TestConfiguration static class Config {
		@Bean @Primary RecoveryChain recoveryChain() { return new RecoveryChain(); }
	}
	static class RecoveryChain extends BadgeMintWorkerTests.ProbeChain {
		boolean outage, hideReceipts, lateOriginal;
		String ratePoint, balanceFailure;
		String replacementHash;
		List<String> threads = new CopyOnWriteArrayList<>();
		@Override void reset() {
			super.reset(); outage=hideReceipts=lateOriginal=false; ratePoint=balanceFailure=replacementHash=null; threads.clear();
		}
		@Override void rpc() {
			super.rpc(); threads.add(Thread.currentThread().getName());
			if (outage) throw new TransientChainException("RPC_UNAVAILABLE");
		}
		void limit(String point) { if (point.equals(ratePoint)) { rpc(); throw new TransientChainException("RATE_LIMITED"); } }
		@Override public BigInteger minterBalanceWei() {
			limit("balance");
			if (balanceFailure != null) { rpc(); throw new TransientChainException(balanceFailure); }
			return super.minterBalanceWei();
		}
		@Override public Optional<BigInteger> tokenIdOf(String address,String code) { limit("token"); return super.tokenIdOf(address,code); }
		@Override public SentTx sendMint(String address,String code) {
			limit("send");
			if ("send-hash".equals(ratePoint)) {
				rpc(); order.add(code); var tx=fake.sendMint(address,code);
				throw new TransientChainException("RATE_LIMITED",tx.txHash());
			}
			if (lateOriginal) {
				rpc(); order.add(code); lateOriginal=false;
				// Original transaction finally mines before its replacement, whose receipt reverts.
				fake.sendMint(address,code); fake.mineBlocks(1);
				replacementHash="0x"+"a".repeat(64);
				return new SentTx(replacementHash,BigInteger.TEN);
			}
			return super.sendMint(address,code);
		}
		@Override public Optional<TxReceipt> receipt(String hash) {
			limit("receipt");
			if (hideReceipts) { rpc(); return Optional.empty(); }
			if (hash.equals(replacementHash)) { rpc(); return Optional.of(new TxReceipt(TxStatus.REVERTED,1,2,null,null,null,null)); }
			return super.receipt(hash);
		}
	}
	@Autowired BadgeMintWorker worker;
	@Autowired BadgeBalanceMonitor monitor;
	@Autowired BadgeMintRecorder recorder;
	@Autowired BadgeChainEnableSweeper sweeper;
	@Autowired BadgeAwardService award;
	@Autowired UserChainAccountService accounts;
	@Autowired ChainAccountMapper accountMapper;
	@Autowired MintJobMapper jobs;
	@MockitoSpyBean BadgeMapper badges;
	@Autowired BadgeMintProperties settings;
	@Autowired ChainProperties chainSettings;
	@Autowired RecoveryChain chain;
	@Autowired JdbcTemplate jdbc;
	@Autowired org.apache.ibatis.session.SqlSession sqlSession;
	@Autowired MockMvc mvc;
	@Autowired ObjectMapper json;
	@Autowired JwtTokenProvider tokens;
	@Autowired GroupService groups;
	@Autowired com.sapphire.hawe.group.service.MembershipService memberships;
	@Autowired @Qualifier("badgeMintScheduler") ThreadPoolTaskScheduler scheduler;
	List<Long> users=new ArrayList<>();
	LocalDateTime now;
	@BeforeEach void setup() {
		chain.reset(); now=SeoulTime.now().withNano(0).plusSeconds(1);
		ReflectionTestUtils.setField(monitor,"snapshot",new BadgeBalanceMonitor.Snapshot(null,null,false));
		ReflectionTestUtils.setField(monitor,"forceCheck",false);
		Object workerTarget = AopTestUtils.getUltimateTargetObject(worker);
		ReflectionTestUtils.setField(workerTarget,"rateLimitedUntil",null);
		ReflectionTestUtils.setField(workerTarget,"chainMismatch",false);
		doReturn(null).when(badges).latestConfirmedDeployment();
		doAnswer(call -> {
			List<Long> result=new ArrayList<>();
			for(Long user:users) result.addAll(jdbc.queryForList("SELECT id FROM user_badges WHERE user_id=? AND status='ISSUED_OFFCHAIN'",Long.class,user));
			return result.stream().sorted().limit((int)call.getArgument(0)).toList();
		}).when(badges).findOffchainIds(anyInt());
	}
	@AfterEach void cleanup() {
		for(Long user:users) {
			jdbc.update("DELETE j FROM badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id WHERE b.user_id=?",user);
			accountMapper.deleteByUserId(user);
			jdbc.update("DELETE FROM notifications WHERE from_user_id=? OR to_user_id=?",user,user);
			jdbc.update("DELETE FROM user_badges WHERE user_id=?",user);
			jdbc.update("DELETE FROM users WHERE id=?",user);
		}
	}
	Long user() {
		String email=UUID.randomUUID()+"@test.com";
		jdbc.update("INSERT INTO users(nickname,email,password_hash,terms_agreed_at,privacy_agreed_at) VALUES('recovery-test',?,'unused',NOW(),NOW())",email);
		Long user=jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,email); users.add(user); return user;
	}
	Long award(Long user,String code) { assertTrue(award.award(user,code,now.minusDays(1))); return badges.findIdByUserIdAndCode(user,code); }
	MintJobTarget target(Long badge) { return jobs.findTarget(jdbc.queryForObject("SELECT id FROM badge_mint_jobs WHERE user_badge_id=?",Long.class,badge)); }
	void state(Long badge,MintJobStatus job,BadgeStatus badgeStatus) { assertEquals(job,target(badge).jobStatus()); assertEquals(badgeStatus,target(badge).badgeStatus()); }
	BadgeMintProperties options(int max,Duration dead,boolean reissue) {
		return new BadgeMintProperties(settings.pollInterval(),settings.initialDelay(),settings.batchSize(),max,settings.backoff(),
			settings.confirmWait(),settings.receiptPollInterval(),settings.sweepBatchSize(),settings.stuckAfter(),settings.rateLimitPause(),
			settings.balanceCheckInterval(),settings.minBalanceWei(),settings.resumeBalanceWei(),dead,reissue);
	}
	BadgeMintWorker fresh(BadgeMintProperties properties) {
		return new BadgeMintWorker(chain,accounts,jobs,recorder,sweeper,properties,chainSettings,new BadgeBalanceMonitor(chain,properties),badges);
	}
	@Autowired com.sapphire.hawe.withdraw.service.WithdrawService withdrawal;
	@Autowired com.sapphire.hawe.withdraw.dao.WithdrawMapper withdrawMapper;
	@Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
	@Test void withdrawalDeletesEveryMintStateAndQueuesAddressEvenWhenChainOff() {
		for (String status:List.of("PENDING","SENT","DONE","DEAD")) {
			Long user=user(); Long badge=award(user,"FIRST_SUBMISSION"); String address=accounts.getOrCreateAddress(user);
			jdbc.update("UPDATE badge_mint_jobs SET status=? WHERE user_badge_id=?",status,badge);
			int calls=chain.calls.get(); chain.fake.setEnabled(false);
			try {
				withdrawal.withdraw(user); assertEquals(calls,chain.calls.get());
				assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id=?",Integer.class,user));
				assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM user_chain_accounts WHERE user_id=?",Integer.class,user));
				assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM user_badges WHERE user_id=?",Integer.class,user));
				assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM chain_burn_jobs WHERE address=? AND status='PENDING' AND next_attempt_at > NOW()",Integer.class,address));
			} finally { chain.fake.setEnabled(true); jdbc.update("DELETE FROM chain_burn_jobs WHERE address=?",address); }
		}
		Long without=user(); withdrawal.withdraw(without);
		assertTrue(jdbc.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='chain_burn_jobs'",String.class).stream().noneMatch(n->n.contains("user")));
	}
	@Test void userLockBlocksNewAddressUntilDeletionCommits() throws Exception {
		Long user=user(); var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
		var executor=Executors.newSingleThreadExecutor();
		try {
			java.util.concurrent.atomic.AtomicReference<Future<String>> future=new java.util.concurrent.atomic.AtomicReference<>();
			tx.executeWithoutResult(status -> {
				assertEquals(user,withdrawMapper.lockUser(user));
				future.set(executor.submit(()->accounts.getOrCreateAddress(user)));
				assertThrows(TimeoutException.class,()->future.get().get(250,TimeUnit.MILLISECONDS));
				withdrawal.withdraw(user);
			});
			assertThrows(ExecutionException.class,()->future.get().get(5,TimeUnit.SECONDS));
			assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM user_chain_accounts WHERE user_id=?",Integer.class,user));
		} finally { executor.shutdownNow(); }
	}

	@Test void rpcOutageDoesNotAffectSubmissionAndRecoveryConverges() throws Exception {
		Long owner=user(), other=user(), group=null;
		chain.outage=true;
		try {
			group=groups.createGroup(owner,new GroupCreateRequest("Recovery group",null,null,1,List.of(new MissionSlotRequest(1,"00:00",null)))).id();
			jdbc.update("INSERT INTO group_members(group_id,user_id,role) VALUES(?,?,'MEMBER')",group,other);
			Long mission=jdbc.queryForObject("SELECT id FROM missions WHERE group_id=?",Long.class,group);
			jdbc.update("UPDATE missions SET template='TEXT_FILL_BLANK',params='{}' WHERE id=?",mission);
			mvc.perform(multipart("/api/missions/"+mission+"/submissions").param("text","Recovery test")
				.header("Authorization","Bearer "+tokens.createAccessToken(owner,"recovery-test"))).andExpect(status().isCreated());
			long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
			while(badges.findIdByUserIdAndCode(owner,"FIRST_SUBMISSION")==null && System.nanoTime()<deadline) Thread.sleep(25);
			Long badge=badges.findIdByUserIdAndCode(owner,"FIRST_SUBMISSION"); assertNotNull(badge);
			state(badge,MintJobStatus.PENDING,BadgeStatus.EARNED);
			assertEquals(0,chain.calls.get()); assertTrue(chain.threads.isEmpty());
			scheduler.submit(() -> worker.processOnce(now)).get(10,TimeUnit.SECONDS);
			state(badge,MintJobStatus.PENDING,BadgeStatus.EARNED);
			chain.outage=false;
			scheduler.submit(() -> worker.processOnce(now.plusSeconds(31))).get(10,TimeUnit.SECONDS);
			state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
			assertTrue(chain.threads.stream().allMatch(t -> t.startsWith("badge-mint-")));
			assertEquals(1,chain.order.size());
			assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM user_badges WHERE user_id=? AND status<>'CONFIRMED'",Integer.class,owner));
		} finally {
			if(group!=null) { memberships.leaveGroup(other,group,null); memberships.leaveGroup(owner,group,null); }
		}
	}
	@Test void balanceHysteresisAndInsufficientFundsPauseOnlySends() {
		Long badge=award(user(),"FIRST_SUBMISSION");
		chain.fake.setBalanceWei(settings.minBalanceWei().subtract(BigInteger.ONE)); worker.processOnce(now);
		assertTrue(monitor.snapshot().paused()); assertTrue(chain.order.isEmpty());
		Long second=award(user(),"STREAK_7");
		chain.fake.setBalanceWei(settings.minBalanceWei()); worker.processOnce(now.plusMinutes(5));
		assertTrue(monitor.snapshot().paused()); assertTrue(chain.order.isEmpty());
		chain.balanceFailure="RPC_UNAVAILABLE"; worker.processOnce(now.plusMinutes(10));
		assertTrue(monitor.snapshot().paused()); assertEquals(now.plusMinutes(5),monitor.snapshot().checkedAt());
		chain.balanceFailure=null; chain.fake.setBalanceWei(settings.resumeBalanceWei()); worker.processOnce(now.plusMinutes(11));
		state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED); state(second,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
		Long third=award(user(),"STREAK_30"); chain.fake.failNext(1,new TransientChainException("INSUFFICIENT_FUNDS"));
		worker.processOnce(now.plusMinutes(12)); assertTrue(monitor.snapshot().paused()); assertEquals(1,target(third).attempts());
		worker.processOnce(now.plusMinutes(12).plusSeconds(31));
		assertFalse(monitor.snapshot().paused()); state(third,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
	}
	@Test void restartChecksSentWithoutResendingAndPausedStillChecksReceipts() {
		Long badge=award(user(),"FIRST_SUBMISSION");
		chain.fake.delayReceipts(3); worker.processOnce(now); state(badge,MintJobStatus.SENT,BadgeStatus.MINTING);
		chain.fake.mineBlocks(3); chain.fake.setBalanceWei(BigInteger.ZERO);
		var restarted=fresh(settings); restarted.processOnce(now.plusSeconds(1));
		state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED); assertEquals(1,chain.order.size());
	}
	@Test void stuckExistingTokenConfirmsAndBeforeDeadlineDoesNothing() {
		Long badge=award(user(),"FIRST_SUBMISSION");
		chain.hideReceipts=true; worker.processOnce(now); String hash=target(badge).txHash();
		worker.processOnce(now.plusMinutes(9)); state(badge,MintJobStatus.SENT,BadgeStatus.MINTING); assertEquals(1,target(badge).attempts());
		worker.processOnce(now.plusMinutes(10)); state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
		assertEquals(hash,badges.findByUserIdAndCode(target(badge).userId(),"FIRST_SUBMISSION").txHash()); assertEquals(1,chain.order.size());
	}
	@Test void stuckMissingTokenResetsBothStatesAndCanBeSentAgain() {
		Long badge=award(user(),"FIRST_SUBMISSION");
		chain.hideReceipts=true; chain.fake.revertNext(); worker.processOnce(now);
		chain.fake.setBalanceWei(BigInteger.ZERO); worker.processOnce(now.plusMinutes(10));
		state(badge,MintJobStatus.PENDING,BadgeStatus.EARNED); assertEquals(2,target(badge).attempts());
		assertNull(target(badge).txHash()); assertNull(target(badge).sentAt());
		assertNull(badges.findByUserIdAndCode(target(badge).userId(),"FIRST_SUBMISSION").txHash());
		chain.hideReceipts=false; chain.fake.setBalanceWei(settings.resumeBalanceWei()); worker.processOnce(now.plusMinutes(15));
		state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED); assertEquals(2,chain.order.size());
	}
	@Test void lateOriginalAndRevertedReplacementConvergeWithoutDuplicateToken() {
		Long user=user(),badge=award(user,"FIRST_SUBMISSION");
		chain.hideReceipts=true; chain.fake.revertNext(); worker.processOnce(now);
		chain.fake.setBalanceWei(BigInteger.ZERO); worker.processOnce(now.plusMinutes(10));
		chain.hideReceipts=false; chain.lateOriginal=true; chain.fake.setBalanceWei(settings.resumeBalanceWei());
		worker.processOnce(now.plusMinutes(15)); state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
		assertEquals(1,chain.fake.tokensOf(accounts.findAddress(user).orElseThrow()).size());
		assertEquals(2,chain.order.size()); assertEquals(chain.replacementHash,target(badge).txHash());
	}
	@Test void stuckRetriesRespectMaxAndTransientLookupKeepsSent() {
		Long badge=award(user(),"FIRST_SUBMISSION");
		chain.hideReceipts=true; chain.fake.revertNext(); worker.processOnce(now);
		chain.outage=true; worker.processOnce(now.plusMinutes(10));
		state(badge,MintJobStatus.SENT,BadgeStatus.MINTING); assertEquals(1,target(badge).attempts());
		chain.outage=false; fresh(options(2,null,false)).processOnce(now.plusMinutes(11));
		state(badge,MintJobStatus.DEAD,BadgeStatus.FAILED); assertEquals(2,target(badge).attempts());
	}
	@Test void rateLimitsAtEveryRpcStagePauseWholeTickWithoutAttemptConsumption() {
		for(String point:List.of("balance","token","send","receipt")) {
			Long badge=award(user(),"FIRST_SUBMISSION");
			var local=fresh(settings);
			if(point.equals("receipt")) { chain.fake.delayReceipts(5); local.processOnce(now); }
			int attempts=target(badge).attempts();
			chain.ratePoint=point; local.processOnce(now.plusSeconds(1));
			assertEquals(attempts,target(badge).attempts()); assertEquals(now.plusSeconds(61),local.rateLimitedUntil());
			int calls=chain.calls.get(); local.processOnce(now.plusSeconds(60)); assertEquals(calls,chain.calls.get());
			chain.ratePoint=null; chain.fake.delayReceipts(0); chain.fake.mineBlocks(5);
			local.processOnce(now.plusSeconds(62)); state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
		}
	}
	@Test void rateLimitedSendWithPossibleHashIsRecordedWithoutResendOrRetryIncrement() {
		Long badge=award(user(),"FIRST_SUBMISSION");
		chain.ratePoint="send-hash"; worker.processOnce(now);
		state(badge,MintJobStatus.SENT,BadgeStatus.MINTING); assertEquals(0,target(badge).attempts()); assertNotNull(target(badge).txHash());
		chain.ratePoint=null; chain.fake.mineBlocks(1); worker.processOnce(now.plusSeconds(61));
		state(badge,MintJobStatus.DONE,BadgeStatus.CONFIRMED); assertEquals(1,chain.order.size());
	}
	@Test void deadRetryIsOffByDefaultAndRevivesOnlyOnceWhenOldEnough() {
		Long badge=award(user(),"FIRST_SUBMISSION"); chain.fake.failNext(1,new PermanentChainException("NOT_MINTER")); worker.processOnce(now);
		jdbc.update("UPDATE badge_mint_jobs SET updated_at=? WHERE user_badge_id=?",now.minusHours(2),badge);
		worker.processOnce(now.plusMinutes(1)); state(badge,MintJobStatus.DEAD,BadgeStatus.FAILED);
		chain.fake.setBalanceWei(BigInteger.ZERO);
		var enabled=fresh(options(4,Duration.ofHours(1),false)); enabled.processOnce(now);
		state(badge,MintJobStatus.PENDING,BadgeStatus.EARNED); assertEquals(0,target(badge).attempts());
		assertEquals(1,jdbc.queryForObject("SELECT dead_retries FROM badge_mint_jobs WHERE user_badge_id=?",Integer.class,badge));
		recorder.recordDead(target(badge),"NOT_MINTER");
		jdbc.update("UPDATE badge_mint_jobs SET updated_at=? WHERE user_badge_id=?",now.minusHours(2),badge);
		enabled.processOnce(now.plusMinutes(1)); state(badge,MintJobStatus.DEAD,BadgeStatus.FAILED);
		Long recent=award(user(),"STREAK_7"); recorder.recordDead(target(recent),"NOT_MINTER");
		enabled.processOnce(now); state(recent,MintJobStatus.DEAD,BadgeStatus.FAILED);
	}
	@Test void deploymentMismatchBlocksSendsRecoveryAndDeadRetryUnlessExplicitlyOverridden() {
		Long confirmed=award(user(),"FIRST_SUBMISSION"); worker.processOnce(now);
		assertEquals(chainSettings.contractAddress(),jdbc.queryForObject("SELECT contract_address FROM user_badges WHERE id=?",String.class,confirmed));
		doAnswer(call -> sqlSession.selectOne("com.sapphire.hawe.badge.dao.BadgeMapper.latestConfirmedDeployment"))
				.when(badges).latestConfirmedDeployment();
		jdbc.update("UPDATE user_badges SET contract_address=?, confirmed_at=? WHERE id=?","0x"+"2".repeat(40),now.plusYears(1),confirmed);
		Long pending=award(user(),"STREAK_7");
		int sends=chain.order.size(); worker.processOnce(now); assertTrue(worker.chainMismatch()); assertEquals(sends,chain.order.size());
		state(pending,MintJobStatus.PENDING,BadgeStatus.EARNED);
		jdbc.update("UPDATE user_badges SET confirmed_at=? WHERE id=?",now.minusDays(1),confirmed);
		fresh(options(4,null,true)).processOnce(now); state(pending,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
		jdbc.update("UPDATE user_badges SET contract_address=NULL, chain_id=84532, confirmed_at=? WHERE id=?",now.plusYears(2),pending);
		Long third=award(user(),"STREAK_30"); worker.processOnce(now); state(third,MintJobStatus.PENDING,BadgeStatus.EARNED);
		jdbc.update("UPDATE user_badges SET chain_id=31337 WHERE id=?",pending);
		worker.processOnce(now); assertFalse(worker.chainMismatch()); state(third,MintJobStatus.DONE,BadgeStatus.CONFIRMED);
	}
	@Test void mismatchKeepsStuckAndDeadJobsUnchangedAndPairedRecoveryRollsBack() {
		Long stuck=award(user(),"FIRST_SUBMISSION");
		accounts.getOrCreateAddress(target(stuck).userId());
		recorder.recordSent(target(stuck),"0x"+"8".repeat(64),now.minusMinutes(11),null);
		Long dead=award(user(),"STREAK_7"); recorder.recordDead(target(dead),"NOT_MINTER");
		jdbc.update("UPDATE badge_mint_jobs SET updated_at=? WHERE user_badge_id=?",now.minusHours(2),dead);
		doReturn(new ChainDeployment(84532L,null)).when(badges).latestConfirmedDeployment();
		fresh(options(4,Duration.ofHours(1),false)).processOnce(now);
		state(stuck,MintJobStatus.SENT,BadgeStatus.MINTING); state(dead,MintJobStatus.DEAD,BadgeStatus.FAILED);
		assertEquals(0,chain.order.size());
		doReturn(0).when(badges).revertMinting(stuck);
		assertFalse(recorder.recoverStuck(target(stuck),now,4));
		state(stuck,MintJobStatus.SENT,BadgeStatus.MINTING); assertEquals(1,target(stuck).attempts());
		doReturn(0).when(badges).reviveFailed(dead);
		assertFalse(recorder.retryDead(target(dead),now));
		state(dead,MintJobStatus.DEAD,BadgeStatus.FAILED);
		assertEquals(0,jdbc.queryForObject("SELECT dead_retries FROM badge_mint_jobs WHERE user_badge_id=?",Integer.class,dead));
	}
	@Test void adminStatusRequiresTokenAndUsesOnlyCachedChainValues() throws Exception {
		Long user=user(),badge=award(user,"FIRST_SUBMISSION");
		chain.fake.failNext(1,new TransientChainException("RPC_UNAVAILABLE")); worker.processOnce(now);
		Long sent=award(user,"STREAK_7"); String hash="0x"+"7".repeat(64); recorder.recordSent(target(sent),hash,now.minusSeconds(12),null);
		int calls=chain.calls.get(); String url="/internal/badges/chain-status";
		mvc.perform(get(url)).andExpect(status().isNotFound());
		mvc.perform(get(url).header("X-Admin-Token","wrong")).andExpect(status().isNotFound());
		mvc.perform(get(url).header("Authorization","Bearer "+tokens.createAccessToken(user,"test"))).andExpect(status().isNotFound());
		String body=mvc.perform(get(url).header("X-Admin-Token","recovery-admin")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertEquals(calls,chain.calls.get());
		var node=json.readTree(body);
		assertEquals(Set.of("enabled","usable","chainId","contractAddress","minterBalanceWei","balanceCheckedAt","paused",
			"rateLimitedUntil","chainMismatch","reissueMode","jobs","oldestPendingAgeSeconds","oldestSentAgeSeconds","lastErrorCodes","burnJobs"),new HashSet<>(node.propertyNames()));
		assertTrue(node.get("enabled").asBoolean()); assertTrue(node.get("usable").asBoolean());
		assertEquals("1000000000000000000",node.get("minterBalanceWei").asString());
		assertTrue(node.get("lastErrorCodes").toString().contains("RPC_UNAVAILABLE"));
		assertFalse(body.contains(accounts.findAddress(user).orElseThrow())); assertFalse(body.contains(chain.minterAddress()));
		assertFalse(body.contains(hash)); assertFalse(body.contains("userId")); assertFalse(body.contains("tx_hash"));
		Files.writeString(Path.of("target/c4-admin-status-sample.json"),body);
	}
	@Test void databaseClockMatchesSeoulTimeForDeadRetryAge() {
		assertEquals("+09:00",jdbc.queryForObject("SELECT @@session.time_zone",String.class));
		LocalDateTime databaseNow=jdbc.queryForObject("SELECT CURRENT_TIMESTAMP()",LocalDateTime.class);
		assertTrue(Math.abs(Duration.between(databaseNow,SeoulTime.now()).toSeconds())<5);
		assertEquals(32400,jdbc.queryForObject("SELECT TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(),CURRENT_TIMESTAMP())",Integer.class));
	}
}
