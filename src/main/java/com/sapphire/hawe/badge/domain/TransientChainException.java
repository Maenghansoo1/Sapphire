package com.sapphire.hawe.badge.domain;

public final class TransientChainException extends ChainException {
	public TransientChainException(String reason) { this(reason, null); }
	public TransientChainException(String reason, String possibleTxHash) { super(reason, possibleTxHash); }
}
