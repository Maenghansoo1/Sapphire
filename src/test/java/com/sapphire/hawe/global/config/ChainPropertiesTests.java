package com.sapphire.hawe.global.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ChainPropertiesTests {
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
