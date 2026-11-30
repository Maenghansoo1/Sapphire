package com.sapphire.hawe.badge.dao;

import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ChainAccountMapperTests {
	@Autowired ChainAccountMapper mapper;
	@Autowired JdbcTemplate jdbc;
	private static final String ADDRESS = "0x52908400098527886E0F7030069857D2E4169EE7";
	private Long user() {
		String email = UUID.randomUUID() + "@test.com";
		jdbc.update("INSERT INTO users (nickname, email, password_hash, terms_agreed_at, privacy_agreed_at) VALUES (?, ?, 'unused', NOW(), NOW())", "chain-test", email);
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}
	@Test void insertsMapsAndDeletesWithDatabaseTimestamp() {
		Long userId = user(); assertNull(mapper.findByUserId(userId));
		assertEquals(1, mapper.insert(userId, ADDRESS));
		var row = mapper.findByUserId(userId);
		assertEquals(userId, row.userId()); assertEquals(ADDRESS, row.address()); assertNotNull(row.createdAt());
		assertEquals(1, mapper.deleteByUserId(userId)); assertNull(mapper.findByUserId(userId));
		assertEquals(0, mapper.deleteByUserId(userId));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '7' AND success = 1", Integer.class));
	}
	@Test void rejectsDuplicateUserAndCaseInsensitiveAddressAndMissingParent() {
		Long first = user(), second = user(); mapper.insert(first, ADDRESS);
		assertThrows(DuplicateKeyException.class, () -> mapper.insert(first, "0x" + "1".repeat(40)));
		assertThrows(DuplicateKeyException.class, () -> mapper.insert(second, ADDRESS));
		assertThrows(DuplicateKeyException.class, () -> mapper.insert(second, ADDRESS.toLowerCase(Locale.ROOT)));
		assertThrows(DataIntegrityViolationException.class, () -> mapper.insert(-1L, "0x" + "2".repeat(40)));
	}
}
