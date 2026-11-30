package com.sapphire.hawe.global.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ChainPropertiesTests {
	@Test void rpcDefaultsValidationAndRedaction() {
		var defaults = new ChainProperties(false);
		assertEquals(2, defaults.confirmations()); assertEquals(500000L, defaults.gasLimitCap());
		assertEquals(java.time.Duration.ofSeconds(3), defaults.connectTimeout());
		assertEquals(java.time.Duration.ofSeconds(10), defaults.readTimeout());
		assertEquals(java.math.BigDecimal.ONE, defaults.maxFeePerGasGwei()); assertFalse(defaults.usable());
		String url = "https://user:pw@host:8545/v2/SECRET?key=x";
		assertEquals("https://host:8545/***", ChainProperties.maskRpcUrl(url));
		var usable = new ChainProperties(true, null, url, 84532L, "0x" + "1".repeat(40), null, null, null, null, null, null);
		assertTrue(usable.usable());
		for (String hidden : new String[] { "SECRET", "key", "pw", "user" }) assertFalse(usable.toString().contains(hidden));
		assertThrows(IllegalArgumentException.class, () -> new ChainProperties(true, null, "ftp://host", 1L, null, null, null, null, null, null, null));
		assertThrows(IllegalArgumentException.class, () -> new ChainProperties(true, null, null, 1L, "bad", null, null, null, null, null, null));
		assertThrows(IllegalArgumentException.class, () -> new ChainProperties(false, null, null, null, null, null, 0, null, null, null, null));
	}
	@Test
	void defaultsAndOneArgumentConstructorStayCompatible() {
		assertEquals("http://localhost:8080", new ChainProperties(false, null).metadataBaseUrl());
		assertEquals("http://localhost:8080", new ChainProperties(false).metadataBaseUrl());
		assertFalse(new ChainProperties(false).enabled());
		assertTrue(new ChainProperties(true).enabled());
		assertEquals("http://localhost:8080", new ChainProperties(false, "  ").metadataBaseUrl());
	}

	@Test
	void trimsAndValidatesPublicBaseUrl() {
		assertEquals("https://badges.example.com", new ChainProperties(true,
				" https://badges.example.com/// ").metadataBaseUrl());
		assertThrows(IllegalArgumentException.class, () -> new ChainProperties(false, "ftp://example.com"));
		assertThrows(IllegalArgumentException.class, () -> new ChainProperties(false, "/"));
	}
}
