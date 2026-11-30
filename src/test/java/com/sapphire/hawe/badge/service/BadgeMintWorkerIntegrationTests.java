package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.*;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.ChainProperties;
import com.sapphire.hawe.global.time.SeoulTime;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.annotation.DirtiesContext;
import org.web3j.crypto.Credentials;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

@Tag("chain-it")
@EnabledIfEnvironmentVariable(named = "HAWE_CHAIN_IT_RPC_URL", matches = ".+")
@SpringBootTest(properties = {"hawe.chain.enabled=true", "hawe.chain.chain-id=31337", "hawe.chain.confirmations=1",
		"hawe.chain.contract-address=${HAWE_CHAIN_IT_CONTRACT}",
		"hawe.chain.worker.initial-delay=1h", "hawe.chain.worker.poll-interval=1h",
		"hawe.chain.worker.confirm-wait=5s", "hawe.chain.worker.receipt-poll-interval=100ms"})
@Import(BadgeMintWorkerIntegrationTests.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BadgeMintWorkerIntegrationTests {
	@TestConfiguration static class Config {
		@Bean @Primary BadgeChainClient realLocalChain() {
			var p = new ChainProperties(true, null, System.getenv("HAWE_CHAIN_IT_RPC_URL"), 31337L,
					System.getenv("HAWE_CHAIN_IT_CONTRACT"), null, 1, 500000L, BigDecimal.TEN, null, null);
			return new JsonRpcBadgeChainClient(p, () -> Optional.of(Credentials.create(System.getenv("HAWE_CHAIN_IT_MINTER_KEY"))), new ObjectMapper());
		}
	}
	@Autowired com.sapphire.hawe.withdraw.service.WithdrawService withdrawal;
	@Autowired ChainBurnWorker burnWorker;
	@Autowired BadgeAwardService award;
	@Autowired BadgeMintWorker worker;
	@MockitoSpyBean BadgeMapper badges;
	@Autowired BadgeChainClient chain;
	@Autowired ChainAccountMapper accounts;
	@Autowired JdbcTemplate jdbc;
	@MockitoBean BadgeChainEnableSweeper sweeper;
	@Test void actualMintConfirmsWithReceiptToken() {
		// Shared development DB may contain confirmations from another test deployment.
		doReturn(null).when(badges).latestConfirmedDeployment();
		String email = UUID.randomUUID() + "@test.com";
		jdbc.update("INSERT INTO users (nickname,email,password_hash,terms_agreed_at,privacy_agreed_at) VALUES ('mint-it',?,'unused',NOW(),NOW())", email);
		Long user = jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
		try {
			assertTrue(award.award(user, "FIRST_SUBMISSION", SeoulTime.now()));
			worker.processOnce(SeoulTime.now().plusSeconds(1));
			var badge = badges.findByUserIdAndCode(user, "FIRST_SUBMISSION");
			assertEquals(BadgeStatus.CONFIRMED, badge.status());
			var receipt = chain.receipt(badge.txHash()).orElseThrow();
			assertEquals(receipt.issuedTokenId().toString(), badge.tokenId());
			assertEquals(31337, badge.chainId()); assertNotNull(badge.confirmedAt());
			assertEquals(System.getenv("HAWE_CHAIN_IT_CONTRACT"), jdbc.queryForObject(
					"SELECT contract_address FROM user_badges WHERE id=?", String.class, badge.id()));
			String address=jdbc.queryForObject("SELECT address FROM user_chain_accounts WHERE user_id=?",String.class,user);
			withdrawal.withdraw(user);
			try {
				for (int i=0;i<4;i++) burnWorker.processDue(SeoulTime.now().plusMinutes(11+i*11));
				assertTrue(chain.tokensOf(address).isEmpty());
				assertEquals("DONE",jdbc.queryForObject("SELECT status FROM chain_burn_jobs WHERE address=? ORDER BY id DESC LIMIT 1",String.class,address));
			} finally { jdbc.update("DELETE FROM chain_burn_jobs WHERE address=?",address); }
			
		} finally {
			jdbc.update("DELETE j FROM badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id WHERE b.user_id=?", user);
			accounts.deleteByUserId(user);
			jdbc.update("DELETE FROM user_badges WHERE user_id=?", user);
			jdbc.update("DELETE FROM users WHERE id=?", user);
		}
	}
}
