package com.sapphire.hawe.global.config;
import java.time.Duration;
import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BadgeMintPropertiesTests {
	@Test void defaultsAndCappedBackoff() {
		var p = new BadgeMintProperties(null,null,null,null,null,null,null,null);
		assertEquals(Duration.ofSeconds(15), p.pollInterval());
		assertEquals(8, p.maxAttempts());
		assertEquals(Duration.ofSeconds(30), p.delay(1));
		assertEquals(Duration.ofHours(1), p.delay(100));
		assertEquals(Duration.ofMinutes(10), p.stuckAfter());
		assertEquals(Duration.ofSeconds(60), p.rateLimitPause());
		assertEquals(Duration.ofMinutes(5), p.balanceCheckInterval());
		assertNull(p.deadRetryAfter());
		assertFalse(p.reissueMode());
	}
	@Test void recoveryBoundsRejectInvalidDurationsAndBalanceThresholds() {
		for (int index = 0; index < 4; index++) {
			int invalid = index;
			assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(null,null,null,null,null,null,null,null,
					invalid == 0 ? Duration.ZERO : null, invalid == 1 ? Duration.ZERO : null,
					invalid == 2 ? Duration.ZERO : null, null,null,invalid == 3 ? Duration.ZERO : null,null));
		}
		assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(null,null,null,null,null,null,null,null,
				null,null,null,BigInteger.valueOf(-1),null,null,null));
		assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(null,null,null,null,null,null,null,null,
				null,null,null,BigInteger.ONE,BigInteger.ONE,null,null));
	}
	@Test void invalidLimitsFailButZeroConfirmWaitIsAllowed() {
		assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(Duration.ZERO,null,null,null,null,null,null,null));
		assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(null,null,0,null,null,null,null,null));
		assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(null,null,null,null,List.of(),null,null,null));
		assertThrows(IllegalArgumentException.class, () -> new BadgeMintProperties(null,null,null,null,List.of(Duration.ZERO),null,null,null));
		assertDoesNotThrow(() -> new BadgeMintProperties(null,null,null,null,null,Duration.ZERO,null,null));
	}
}
