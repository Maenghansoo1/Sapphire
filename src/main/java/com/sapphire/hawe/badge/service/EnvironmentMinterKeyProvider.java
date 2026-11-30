package com.sapphire.hawe.badge.service;

import java.math.BigInteger;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.web3j.crypto.Credentials;
import org.bouncycastle.crypto.ec.CustomNamedCurves;

@Component
public class EnvironmentMinterKeyProvider implements MinterKeyProvider {
	private static final Logger log = LoggerFactory.getLogger(EnvironmentMinterKeyProvider.class);
	private final Environment environment;
	private Optional<Credentials> cached;
	public EnvironmentMinterKeyProvider(Environment environment) { this.environment = environment; }
	@Override public synchronized Optional<Credentials> credentials() {
		if (cached != null) return cached;
		cached = Optional.empty();
		String key = environment.getProperty("HAWE_CHAIN_MINTER_KEY");
		if (key == null || key.isBlank()) { log.warn("발급 키 없음"); return cached; }
		try {
			if (!key.matches("(?:0x)?[0-9a-fA-F]{64}")) throw new IllegalArgumentException();
			BigInteger scalar = new BigInteger(key.replaceFirst("^0x", ""), 16);
			if (scalar.signum() <= 0 || scalar.compareTo(CustomNamedCurves.getByName("secp256k1").getN()) >= 0) throw new IllegalArgumentException();
			cached = Optional.of(Credentials.create(key));
		} catch (RuntimeException e) { log.warn("발급 키 형식 오류"); }
		return cached;
	}
	@Override public String toString() { return "EnvironmentMinterKeyProvider[redacted]"; }
}
