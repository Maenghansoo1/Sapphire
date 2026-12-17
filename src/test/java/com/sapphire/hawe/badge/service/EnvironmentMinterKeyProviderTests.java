package com.sapphire.hawe.badge.service;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.web3j.crypto.Credentials;
import static org.junit.jupiter.api.Assertions.*;

class EnvironmentMinterKeyProviderTests {
	@Test void loadsOnceFromSpringEnvironmentAndRedactsKey() {
		String key = String.format("%064x", BigInteger.ONE);
		var env = new MockEnvironment().withProperty("HAWE_CHAIN_MINTER_KEY", key);
		var provider = new EnvironmentMinterKeyProvider(env);
		assertEquals(Credentials.create(key).getAddress(), provider.credentials().orElseThrow().getAddress());
		env.setProperty("HAWE_CHAIN_MINTER_KEY", "invalid"); assertTrue(provider.credentials().isPresent());
		assertFalse(provider.toString().contains(key));
	}
	@Test void missingMalformedAndOutOfRangeKeysAreUnavailable() {
		assertTrue(new EnvironmentMinterKeyProvider(new MockEnvironment()).credentials().isEmpty());
		for (String key : new String[] { "wrong", "0".repeat(64), "f".repeat(64) }) {
			var provider = new EnvironmentMinterKeyProvider(new MockEnvironment().withProperty("HAWE_CHAIN_MINTER_KEY", key));
			assertTrue(provider.credentials().isEmpty()); assertTrue(provider.credentials().isEmpty());
		}
	}
}
