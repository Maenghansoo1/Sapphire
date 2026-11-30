package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.ChainAccountMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class UserChainAccountServiceTests {
	@Autowired UserChainAccountService service;
	@Autowired ChainAccountMapper mapper;
	@Autowired JdbcTemplate jdbc;
	@Autowired PlatformTransactionManager transactions;
	@MockitoSpyBean UserAddressAllocator allocator;
	private final List<Long> users = new ArrayList<>();

	private Long user() {
		String email = UUID.randomUUID() + "@test.com";
		jdbc.update("INSERT INTO users (nickname, email, password_hash, terms_agreed_at, privacy_agreed_at) VALUES (?, ?, 'unused', NOW(), NOW())", "chain-test", email);
		Long id = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
		users.add(id);
		return id;
	}

	@AfterEach void cleanup() {
		for (Long user : users) {
			mapper.deleteByUserId(user);
			jdbc.update("DELETE FROM users WHERE id = ?", user);
		}
	}

	@Test void returnsStableAddressPerUserAndLookupDoesNotAllocate() {
		Long first = user(), second = user();
		assertTrue(service.findAddress(first).isEmpty());
		verifyNoInteractions(allocator);
		String address = service.getOrCreateAddress(first);
		assertEquals(address, service.getOrCreateAddress(first));
		assertEquals(address, service.findAddress(first).orElseThrow());
		assertNotEquals(address, service.getOrCreateAddress(second));
	}

	@Test void retriesAddressCollisionsWithoutMarkingCallerTransactionRollbackOnly() {
		String used = service.getOrCreateAddress(user());
		String fresh = new RandomAddressAllocator().allocate();
		Long target = user();
		clearInvocations(allocator);
		doReturn(used, used, fresh).when(allocator).allocate();
		new TransactionTemplate(transactions).executeWithoutResult(status -> {
			assertEquals(fresh, service.getOrCreateAddress(target));
			assertFalse(status.isRollbackOnly());
			assertEquals(fresh, mapper.findByUserId(target).address());
		});
		verify(allocator, times(3)).allocate();
		assertEquals(fresh, service.findAddress(target).orElseThrow());
	}

	@Test void boundsCollisionAttemptsAndPropagatesForeignKeyViolation() {
		String used = service.getOrCreateAddress(user());
		Long target = user();
		clearInvocations(allocator);
		doReturn(used).when(allocator).allocate();
		var error = assertThrows(IllegalStateException.class, () -> service.getOrCreateAddress(target));
		assertEquals("익명 주소 할당 실패", error.getMessage());
		assertFalse(error.getMessage().contains(used));
		assertFalse(error.getMessage().contains(target.toString()));
		verify(allocator, times(5)).allocate();
		assertTrue(service.findAddress(target).isEmpty());
		doReturn(new RandomAddressAllocator().allocate()).when(allocator).allocate();
		assertThrows(DataIntegrityViolationException.class, () -> service.getOrCreateAddress(-1L));
	}

	@Test void callerRollbackLeavesMappingButRollsBackCallerWrite() {
		Long target = user(), marker = user();
		String address = new TransactionTemplate(transactions).execute(status -> {
			jdbc.update("UPDATE users SET nickname = 'rolled-back-write' WHERE id = ?", marker);
			String allocated = service.getOrCreateAddress(target);
			status.setRollbackOnly();
			return allocated;
		});
		assertEquals(address, service.findAddress(target).orElseThrow());
		assertEquals("chain-test", jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class, marker));
	}
}
