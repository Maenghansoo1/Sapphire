package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.ChainAccountMapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class UserChainAccountConcurrencyTests {
	@Autowired ChainAccountMapper mapper;
	@Autowired UserChainAccountService service;
	@Autowired JdbcTemplate jdbc;
	@Autowired PlatformTransactionManager transactions;
	@MockitoSpyBean UserAddressAllocator allocator;
	private final List<Long> users = new ArrayList<>();
	private Long user() {
		String email = UUID.randomUUID() + "@test.com";
		jdbc.update("INSERT INTO users (nickname, email, password_hash, terms_agreed_at, privacy_agreed_at) VALUES (?, ?, 'unused', NOW(), NOW())", "chain-race-test", email);
		Long id = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email); users.add(id); return id;
	}
	@AfterEach void cleanup() {
		for (Long user : users) { mapper.deleteByUserId(user); jdbc.update("DELETE FROM users WHERE id = ?", user); }
	}
	private static void await(CountDownLatch latch) {
		try { assertTrue(latch.await(10, TimeUnit.SECONDS), "Concurrent operation deadline exceeded"); }
		catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
	}
	@Test void simultaneousCreationReturnsOnePersistedAddress() throws Exception {
		Long user = user(); var bothAllocating = new CountDownLatch(2); var start = new CountDownLatch(1);
		doAnswer(invocation -> {
			bothAllocating.countDown(); await(bothAllocating); return invocation.callRealMethod();
		}).when(allocator).allocate();
		try (var executor = Executors.newFixedThreadPool(2)) {
			Callable<String> operation = () -> { await(start); return service.getOrCreateAddress(user); };
			var first = executor.submit(operation); var second = executor.submit(operation); start.countDown();
			assertEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
			assertEquals(first.get(), mapper.findByUserId(user).address());
		}
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM user_chain_accounts WHERE user_id = ?", Integer.class, user));
	}
	@Test void suspendedSnapshotPreservesEarlierCallerWriteAndFindsWinner() throws Exception {
		Long marker = user();
		Long user = user(); var snapshotReady = new CountDownLatch(1); var winnerCommitted = new CountDownLatch(1);
		AtomicInteger attempts = new AtomicInteger();
		AtomicReference<Thread> caller = new AtomicReference<>();
		doAnswer(invocation -> {
			if (Thread.currentThread() == caller.get()) attempts.incrementAndGet();
			return invocation.callRealMethod();
		}).when(allocator).allocate();
		var template = new TransactionTemplate(transactions);
		template.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var first = executor.submit(() -> template.execute(status -> {
				caller.set(Thread.currentThread());
				jdbc.update("UPDATE users SET nickname = 'preserved-write' WHERE id = ?", marker);
				assertTrue(service.findAddress(user).isEmpty()); snapshotReady.countDown(); await(winnerCommitted);
				assertTrue(service.findAddress(user).isEmpty(), "Consistent read must still use the old snapshot");
				String address = service.getOrCreateAddress(user);
				assertFalse(status.isRollbackOnly());
				assertTrue(service.findAddress(user).isEmpty(), "Caller snapshot resumes after allocation");
				return address;
			}));
			var second = executor.submit(() -> {
				await(snapshotReady);
				try { return service.getOrCreateAddress(user); } finally { winnerCommitted.countDown(); }
			});
			assertEquals(second.get(15, TimeUnit.SECONDS), first.get(15, TimeUnit.SECONDS));
		}
		assertTrue(attempts.get() <= 1);
		assertEquals("preserved-write", jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class, marker));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM user_chain_accounts WHERE user_id = ?", Integer.class, user));
	}
}
