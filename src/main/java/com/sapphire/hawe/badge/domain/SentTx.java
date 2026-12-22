package com.sapphire.hawe.badge.domain;

import java.math.BigInteger;

public record SentTx(String txHash, BigInteger nonce) {}
