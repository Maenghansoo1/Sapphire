package com.sapphire.hawe.badge.domain;

import java.util.Optional;

/** Carries reason codes only, never provider messages, credentials or signed payloads. */
public abstract class ChainException extends RuntimeException {
	private final String possibleTxHash;
	protected ChainException(String reason, String possibleTxHash) {
		super(validReason(reason));
		this.possibleTxHash = possibleTxHash != null && possibleTxHash.matches("0x[0-9a-fA-F]{64}") ? possibleTxHash : null;
	}
	private static String validReason(String value) {
		return value != null && value.matches("[A-Z_]+") ? value : "RPC_ERROR";
	}
	public String reason() { return getMessage(); }
	public Optional<String> possibleTxHash() { return Optional.ofNullable(possibleTxHash); }
}
