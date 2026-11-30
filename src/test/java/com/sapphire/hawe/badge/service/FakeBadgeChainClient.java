package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.*;
import java.math.BigInteger;
import java.util.*;

/** Deterministic test double; chain state changes at send, receipt visibility can be delayed. */
public class FakeBadgeChainClient implements BadgeChainClient {
	private record Badge(String owner, String code) {}
	private record Pending(TxReceipt receipt, long visibleAt) {}
	private final Map<BigInteger, Badge> tokens = new LinkedHashMap<>();
	private final Map<String, Pending> receipts = new HashMap<>();
	private final List<SentTx> sent = new ArrayList<>();
	private boolean enabled = true, revertNext, loseNext;
	private long block = 1, sequence, delay;
	private BigInteger nextToken = BigInteger.ONE, balance = BigInteger.TEN.pow(18);
	private int failures;
	private ChainException nextFailure;
	public synchronized void setEnabled(boolean value) { enabled = value; }
	public synchronized void setBalanceWei(BigInteger value) { balance = value; }
	public synchronized void mineBlocks(long count) { if (count < 0) throw new IllegalArgumentException(); block += count; }
	public synchronized void delayReceipts(long blocks) { if (blocks < 0) throw new IllegalArgumentException(); delay = blocks; }
	public synchronized void failNext(int count, ChainException failure) { failures = count; nextFailure = failure; }
	public synchronized void revertNext() { revertNext = true; }
	public synchronized void loseNextResponse() { loseNext = true; }
	public synchronized List<SentTx> sentTransactions() { return List.copyOf(sent); }
	@Override public synchronized boolean enabled() { return enabled; }
	@Override public String minterAddress() { return "0x0000000000000000000000000000000000000001"; }
	private void ready() { if (!enabled) throw new TransientChainException("DISABLED"); }
	@Override public synchronized BigInteger minterBalanceWei() { ready(); return balance; }
	@Override public synchronized long latestBlock() { ready(); return block; }
	@Override public synchronized Optional<BigInteger> tokenIdOf(String owner, String code) {
		ready(); JsonRpcBadgeChainClient.address(owner); JsonRpcBadgeChainClient.code(code);
		return tokens.entrySet().stream().filter(e -> e.getValue().equals(new Badge(owner.toLowerCase(Locale.ROOT), code))).map(Map.Entry::getKey).findFirst();
	}
	@Override public synchronized boolean hasBadge(String owner, String code) { return tokenIdOf(owner, code).isPresent(); }
	@Override public synchronized List<BigInteger> tokensOf(String owner) {
		ready(); JsonRpcBadgeChainClient.address(owner);
		return tokens.entrySet().stream().filter(e -> e.getValue().owner.equalsIgnoreCase(owner)).map(Map.Entry::getKey).toList();
	}
	private void beforeSend() {
		ready();
		if (failures > 0) { failures--; throw nextFailure; }
	}
	@Override public synchronized SentTx sendMint(String owner, String code) {
		beforeSend(); JsonRpcBadgeChainClient.address(owner); JsonRpcBadgeChainClient.code(code);
		if (new BigInteger(owner.substring(2), 16).signum() == 0) throw new PermanentChainException("INVALID_INPUT");
		if (hasBadge(owner, code)) throw new PermanentChainException("ALREADY_ISSUED");
		BigInteger id = nextToken;
		if (!revertNext) { nextToken = nextToken.add(BigInteger.ONE); tokens.put(id, new Badge(owner.toLowerCase(Locale.ROOT), code)); }
		return record(id, owner.toLowerCase(Locale.ROOT), code, null);
	}
	@Override public synchronized SentTx sendBurn(BigInteger id) {
		beforeSend();
		if (id == null || id.signum() < 0 || id.bitLength() > 256) throw new PermanentChainException("INVALID_INPUT");
		if (!tokens.containsKey(id)) throw new PermanentChainException("NONEXISTENT_TOKEN");
		if (!revertNext) tokens.remove(id);
		return record(null, null, null, id);
	}
	private SentTx record(BigInteger id, String owner, String code, BigInteger burned) {
		SentTx tx = new SentTx("0x" + String.format("%064x", ++sequence), BigInteger.valueOf(sequence - 1));
		TxReceipt receipt = new TxReceipt(revertNext ? TxStatus.REVERTED : TxStatus.SUCCESS, block, 1,
				revertNext ? null : id, revertNext ? null : owner, revertNext ? null : code, revertNext ? null : burned);
		revertNext = false;
		sent.add(tx); receipts.put(tx.txHash(), new Pending(receipt, block + delay));
		if (loseNext) { loseNext = false; throw new TransientChainException("TIMEOUT", tx.txHash()); }
		return tx;
	}
	@Override public synchronized Optional<TxReceipt> receipt(String hash) {
		ready();
		if (hash == null || !hash.matches("0x[0-9a-fA-F]{64}")) throw new PermanentChainException("INVALID_INPUT");
		Pending pending = receipts.get(hash);
		if (pending == null || block < pending.visibleAt) return Optional.empty();
		TxReceipt r = pending.receipt;
		return Optional.of(new TxReceipt(r.status(), r.blockNumber(), Math.max(0, block - r.blockNumber() + 1),
				r.issuedTokenId(), r.issuedTo(), r.issuedBadgeCode(), r.burnedTokenId()));
	}
}
