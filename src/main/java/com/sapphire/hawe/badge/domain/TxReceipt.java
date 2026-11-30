package com.sapphire.hawe.badge.domain;

import java.math.BigInteger;

public record TxReceipt(TxStatus status, long blockNumber, long confirmations, BigInteger issuedTokenId,
		String issuedTo, String issuedBadgeCode, BigInteger burnedTokenId) {}
