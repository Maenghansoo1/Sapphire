package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.*;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FakeBadgeChainClientTests {
	private static final String OWNER = "0x0000000000000000000000000000000000000002";
	@Test void issuesBurnsAndReissues() {
		var fake = new FakeBadgeChainClient();
		var mint = fake.sendMint(OWNER, "FIRST_SUBMISSION");
		assertEquals(BigInteger.ONE, fake.receipt(mint.txHash()).orElseThrow().issuedTokenId());
		assertEquals("ALREADY_ISSUED", assertThrows(PermanentChainException.class, () -> fake.sendMint(OWNER, "FIRST_SUBMISSION")).reason());
		assertEquals(BigInteger.ONE, fake.tokensOf(OWNER).getFirst());
		var burn = fake.sendBurn(BigInteger.ONE);
		assertEquals(BigInteger.ONE, fake.receipt(burn.txHash()).orElseThrow().burnedTokenId());
		assertFalse(fake.hasBadge(OWNER, "FIRST_SUBMISSION"));
		fake.sendMint(OWNER, "FIRST_SUBMISSION");
		assertEquals(BigInteger.TWO, fake.tokenIdOf(OWNER, "FIRST_SUBMISSION").orElseThrow());
	}
	@Test void delaysReceiptsAndRecoversLostResponses() {
		var fake = new FakeBadgeChainClient(); fake.delayReceipts(2); fake.loseNextResponse();
		var lost = assertThrows(TransientChainException.class, () -> fake.sendMint(OWNER, "FIRST_SUBMISSION"));
		assertTrue(fake.hasBadge(OWNER, "FIRST_SUBMISSION"));
		String hash = lost.possibleTxHash().orElseThrow();
		assertTrue(fake.receipt(hash).isEmpty()); fake.mineBlocks(2);
		assertEquals(3, fake.receipt(hash).orElseThrow().confirmations());
		assertEquals(1, fake.sentTransactions().size());
	}
	@Test void injectsFailuresAndRevertedReceipts() {
		var fake = new FakeBadgeChainClient(); fake.failNext(2, new TransientChainException("RPC_UNAVAILABLE"));
		for (int i = 0; i < 2; i++) assertThrows(TransientChainException.class, () -> fake.sendMint(OWNER, "FIRST_SUBMISSION"));
		fake.revertNext(); var tx = fake.sendMint(OWNER, "FIRST_SUBMISSION");
		assertEquals(TxStatus.REVERTED, fake.receipt(tx.txHash()).orElseThrow().status());
		assertFalse(fake.hasBadge(OWNER, "FIRST_SUBMISSION"));
		fake.failNext(1, new PermanentChainException("NOT_MINTER"));
		assertThrows(PermanentChainException.class, () -> fake.sendMint(OWNER, "FIRST_SUBMISSION"));
		fake.setEnabled(false); assertFalse(fake.enabled());
		assertEquals("DISABLED", assertThrows(TransientChainException.class, fake::latestBlock).reason());
	}
}
