package com.sapphire.hawe.badge.service;

import java.util.Optional;
import org.web3j.crypto.Credentials;

public interface MinterKeyProvider {
	Optional<Credentials> credentials();
}
