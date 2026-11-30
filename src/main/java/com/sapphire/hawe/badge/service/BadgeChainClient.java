package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.SentTx;
import com.sapphire.hawe.badge.domain.TxReceipt;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

/** Callers serialize sends (C3's single worker). Failures are ChainException subclasses. */
public interface BadgeChainClient {
	boolean enabled();
	/** Returns null when no valid issuing key is available; never calls RPC. */
	String minterAddress();
	BigInteger minterBalanceWei();
	boolean hasBadge(String address, String badgeCode);
	Optional<BigInteger> tokenIdOf(String address, String badgeCode);
	List<BigInteger> tokensOf(String address);
	SentTx sendMint(String address, String badgeCode);
	SentTx sendBurn(BigInteger tokenId);
	Optional<TxReceipt> receipt(String txHash);
	long latestBlock();
}
