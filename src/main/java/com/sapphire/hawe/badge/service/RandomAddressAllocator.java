package com.sapphire.hawe.badge.service;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Arrays;
import org.bouncycastle.crypto.ec.CustomNamedCurves;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;

/**
 * Private bytes are wiped; immutable BigInteger intermediates cannot be wiped and remain local until GC.
 * The key is never used or retained: soulbound badges need no user signatures and give the key no application value.
 */
@Component
@ConditionalOnProperty(name = "hawe.chain.address-allocator", havingValue = "random", matchIfMissing = true)
public class RandomAddressAllocator implements UserAddressAllocator {
	private final SecureRandom random = new SecureRandom();

	@Override
	public String allocate() {
		byte[] bytes = new byte[32];
		try {
			while (true) {
				random.nextBytes(bytes);
				BigInteger scalar = new BigInteger(1, bytes);
				if (scalar.signum() == 0 || scalar.compareTo(CustomNamedCurves.getByName("secp256k1").getN()) >= 0) {
					Arrays.fill(bytes, (byte) 0);
					continue;
				}
				String address = Keys.toChecksumAddress("0x" + Keys.getAddress(Sign.publicKeyFromPrivate(scalar)));
				if (!address.matches("0x[0-9a-fA-F]{40}") || address.equals("0x" + "0".repeat(40))) {
					throw new IllegalStateException("익명 주소 할당 실패");
				}
				return address;
			}
		} finally {
			Arrays.fill(bytes, (byte) 0);
		}
	}
}
