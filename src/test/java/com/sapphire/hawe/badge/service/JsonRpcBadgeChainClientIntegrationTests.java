package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.ChainProperties;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.*;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Keys;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@Tag("chain-it")
class JsonRpcBadgeChainClientIntegrationTests {
	@Test void mintLookupDuplicateAndBurnOnLocalNode() throws Exception {
		String url = System.getenv("HAWE_CHAIN_IT_RPC_URL");
		String contract = System.getenv("HAWE_CHAIN_IT_CONTRACT");
		String key = System.getenv("HAWE_CHAIN_IT_MINTER_KEY");
		Assumptions.assumeTrue(url != null && contract != null && key != null, "Local chain integration inputs absent");
		var properties = new ChainProperties(true, null, url, 31337L, contract, null, 1, 500000L, BigDecimal.TEN, null, null);
		var client = new JsonRpcBadgeChainClient(properties, () -> Optional.of(Credentials.create(key)), new ObjectMapper());
		String owner = "0x" + Keys.getAddress(Keys.createEcKeyPair());
		SentTx mint = client.sendMint(owner, "FIRST_SUBMISSION");
		TxReceipt issued = await(client, mint.txHash());
		assertEquals(TxStatus.SUCCESS, issued.status()); assertNotNull(issued.issuedTokenId());
		assertEquals(owner.toLowerCase(), issued.issuedTo()); assertEquals("FIRST_SUBMISSION", issued.issuedBadgeCode());
		assertTrue(client.hasBadge(owner, "FIRST_SUBMISSION"));
		assertEquals(issued.issuedTokenId(), client.tokenIdOf(owner, "FIRST_SUBMISSION").orElseThrow());
		assertTrue(client.tokensOf(owner).contains(issued.issuedTokenId()));
		assertEquals("ALREADY_ISSUED", assertThrows(PermanentChainException.class, () -> client.sendMint(owner, "FIRST_SUBMISSION")).reason());
		TxReceipt burned = await(client, client.sendBurn(issued.issuedTokenId()).txHash());
		assertEquals(TxStatus.SUCCESS, burned.status()); assertEquals(issued.issuedTokenId(), burned.burnedTokenId());
		assertFalse(client.hasBadge(owner, "FIRST_SUBMISSION")); assertTrue(client.tokensOf(owner).isEmpty());
	}
	private TxReceipt await(BadgeChainClient client, String hash) throws InterruptedException {
		long deadline = System.nanoTime() + java.time.Duration.ofSeconds(8).toNanos();
		while (System.nanoTime() < deadline) {
			var receipt = client.receipt(hash); if (receipt.isPresent()) return receipt.get(); Thread.sleep(100);
		}
		fail("Local chain receipt deadline exceeded"); return null;
	}
}
