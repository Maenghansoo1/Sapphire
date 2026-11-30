package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.ChainAccountMapper;
import com.sapphire.hawe.badge.domain.UserChainAccount;
import java.math.BigInteger;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.web3j.crypto.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class RandomAddressAllocatorTests {
	@Test void generatesOneThousandDistinctChecksummedAddressesWithoutRetainingKeys() throws Exception {
		var allocator = new RandomAddressAllocator();
		Set<String> addresses = new HashSet<>();
		for (int i = 0; i < 1000; i++) {
			String address = allocator.allocate();
			assertTrue(address.matches("0x[0-9a-fA-F]{40}"));
			assertNotEquals("0x" + "0".repeat(40), address);
			assertEquals(Keys.toChecksumAddress(address.toLowerCase(Locale.ROOT)), address);
			assertTrue(addresses.add(address));
		}
		for (var field : RandomAddressAllocator.class.getDeclaredFields())
			assertFalse(Set.of(byte[].class, BigInteger.class, ECKeyPair.class, Credentials.class).contains(field.getType()));
		assertEquals(String.class, RandomAddressAllocator.class.getMethod("allocate").getReturnType());
	}
	@Test void domainStringDoesNotExposeAddressOrUserMapping() {
		String address = new RandomAddressAllocator().allocate();
		String display = new UserChainAccount(987654L, address, null).toString();
		assertTrue(display.contains(address.substring(0, 6) + "…"));
		assertFalse(display.contains(address)); assertFalse(display.contains("987654"));
	}
	@Test void unsupportedAllocatorConfigurationFailsInsteadOfFallingBack() {
		var runner = new ApplicationContextRunner().withUserConfiguration(RandomAddressAllocator.class, UserChainAccountService.class)
				.withBean(ChainAccountMapper.class, () -> mock(ChainAccountMapper.class));
		runner.run(context -> assertNull(context.getStartupFailure()));
		runner.withPropertyValues("hawe.chain.address-allocator=hd").run(context -> assertNotNull(context.getStartupFailure()));
	}
}
