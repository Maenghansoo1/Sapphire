package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.ChainProperties;
import java.math.BigInteger;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.web3j.abi.*;
import org.web3j.abi.datatypes.*;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.abi.datatypes.generated.Uint64;
import org.web3j.crypto.*;
import org.web3j.utils.Numeric;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@EnableConfigurationProperties(ChainProperties.class)
public class JsonRpcBadgeChainClient implements BadgeChainClient {
	private static final Logger log = LoggerFactory.getLogger(JsonRpcBadgeChainClient.class);
	static final List<String> FUNCTIONS = List.of("mint(address,string)", "burn(uint256)", "has(address,string)",
			"tokenIdOf(address,string)", "tokensOfOwner(address)");
	static final String ISSUED = "BadgeIssued(address,uint256,string,uint64)";
	static final String BURNED = "BadgeBurned(uint256)";
	static final Map<String, String> ERRORS = Map.of(
			"AlreadyIssued(address,string)", "ALREADY_ISSUED", "AccessControlUnauthorizedAccount(address,bytes32)", "NOT_MINTER",
			"ERC721NonexistentToken(uint256)", "NONEXISTENT_TOKEN", "InvalidBadgeCode()", "INVALID_INPUT",
			"ZeroAddress()", "INVALID_INPUT", "Soulbound()", "REVERTED");
	private final ChainProperties properties;
	private final MinterKeyProvider keys;
	private final ObjectMapper json;
	private final RestClient rest;
	private final AtomicLong ids = new AtomicLong();
	private volatile boolean chainChecked;

	@Autowired
	public JsonRpcBadgeChainClient(ChainProperties properties, MinterKeyProvider keys, ObjectMapper json) {
		this(properties, keys, json, RestClient.builder().requestFactory(factory(properties)).build());
	}
	JsonRpcBadgeChainClient(ChainProperties properties, MinterKeyProvider keys, ObjectMapper json, RestClient rest) {
		this.properties = properties; this.keys = keys; this.json = json; this.rest = rest;
	}
	private static JdkClientHttpRequestFactory factory(ChainProperties p) {
		var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(p.connectTimeout()).build();
		var factory = new JdkClientHttpRequestFactory(client);
		factory.setReadTimeout(p.readTimeout());
		return factory;
	}
	@Override public boolean enabled() { return properties.usable() && keys.credentials().isPresent(); }
	@Override public String minterAddress() { return keys.credentials().map(Credentials::getAddress).orElse(null); }
	private void requireEnabled() { if (!enabled()) throw new TransientChainException("DISABLED"); }
	private void ready() {
		requireEnabled();
		if (!chainChecked) {
			if (!quantity(rpc("eth_chainId", List.of(), null)).equals(BigInteger.valueOf(properties.chainId())))
				throw new TransientChainException("CHAIN_ID_MISMATCH");
			chainChecked = true;
		}
	}
	static String selector(String signature) { return Hash.sha3String(signature).substring(0, 10); }
	static void address(String value) {
		if (value == null || !value.matches("0x[0-9a-fA-F]{40}")) throw new PermanentChainException("INVALID_INPUT");
	}
	static void code(String value) {
		if (value == null || !value.matches("[A-Z0-9_]{1,40}")) throw new PermanentChainException("INVALID_INPUT");
	}
	private static <T> T decode(Supplier<T> action) {
		try { return action.get(); }
		catch (ChainException e) { throw e; }
		catch (RuntimeException e) { throw new TransientChainException("BAD_RESPONSE"); }
	}
	private static String text(JsonNode node) {
		if (node == null || !node.isString()) throw new TransientChainException("BAD_RESPONSE");
		return node.asString();
	}
	private static BigInteger quantity(JsonNode node) {
		String value = text(node);
		if (!value.matches("0x[0-9a-fA-F]+")) throw new TransientChainException("BAD_RESPONSE");
		return new BigInteger(value.substring(2), 16);
	}
	private static boolean timedOut(Throwable error) {
		for (Throwable cause = error; cause != null; cause = cause.getCause())
			if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) return true;
		return false;
	}
	private JsonNode rpc(String method, List<?> params, String possibleHash) {
		long id = ids.incrementAndGet();
		String body;
		try {
			body = rest.post().uri(properties.rpcUrl()).contentType(MediaType.APPLICATION_JSON)
					.body(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id, "method", method, "params", params)))
					.retrieve().body(String.class);
		} catch (RestClientResponseException e) {
			int status = e.getStatusCode().value();
			if (status >= 400 && status < 500 && status != 401 && status != 403 && status != 429) {
				JsonNode response = null;
				try { response = json.readTree(e.getResponseBodyAsString()); } catch (RuntimeException ignored) { }
				if (response != null && "2.0".equals(response.path("jsonrpc").asString())
						&& response.path("id").isIntegralNumber() && response.path("id").asLong() == id
						&& response.path("error").isObject()) return handleError(response.get("error"), possibleHash);
			}
			String reason = status == 401 || status == 403 ? "RPC_AUTH" : status == 429 ? "RATE_LIMITED" : status >= 500 ? "RPC_UNAVAILABLE" : "RPC_ERROR";
			throw new TransientChainException(reason, possibleHash);
		} catch (ResourceAccessException e) {
			throw new TransientChainException(timedOut(e) ? "TIMEOUT" : "RPC_UNAVAILABLE", possibleHash);
		} catch (RestClientException e) { throw new TransientChainException("RPC_UNAVAILABLE", possibleHash); }
		return decode(() -> {
			JsonNode response = json.readTree(body);
			if (response == null || !response.isObject() || !"2.0".equals(response.path("jsonrpc").asString())
					|| !response.path("id").isIntegralNumber() || response.path("id").asLong() != id)
				throw new TransientChainException("BAD_RESPONSE", possibleHash);
			if (response.hasNonNull("error")) {
				return handleError(response.get("error"), possibleHash);
			}
			if (!response.has("result")) throw new TransientChainException("BAD_RESPONSE", possibleHash);
			return response.get("result");
		});
	}
	private JsonNode handleError(JsonNode error, String possibleHash) {
		String message = error.path("message").asString("").toLowerCase(Locale.ROOT);
		if (possibleHash != null && message.contains("already known")) return json.valueToTree(possibleHash);
		throw rpcError(error, message);
	}
	private static ChainException rpcError(JsonNode error, String message) {
		// Priority: already known (above), nonce/funds, explicit revert, then generic RPC error.
		if (message.contains("nonce too low") || message.contains("nonce too high") || message.contains("replacement transaction underpriced"))
			return new TransientChainException("NONCE_CONFLICT");
		if (message.contains("insufficient funds")) return new TransientChainException("INSUFFICIENT_FUNDS");
		if (error.path("code").asInt() == 3 || message.contains("revert")) {
			String data = revertData(error.get("data"));
			for (var entry : ERRORS.entrySet())
				if (data != null && data.regionMatches(true, 0, selector(entry.getKey()), 0, 10)) return new PermanentChainException(entry.getValue());
			return new PermanentChainException("REVERTED");
		}
		if (error.path("code").asInt() == -32005 || message.contains("rate limit")
				|| message.contains("too many requests") || (message.contains("exceeded") && message.contains("limit")))
			return new TransientChainException("RATE_LIMITED");
		return new TransientChainException("RPC_ERROR");
	}
	private static String revertData(JsonNode node) {
		if (node == null) return null;
		if (node.isObject()) node = node.get("data");
		if (node != null && node.isString() && node.asString().matches("0x(?:[0-9a-fA-F]{2}){4,}")) return node.asString();
		return null;
	}
	private List<Type> call(Function function) {
		ready();
		String result = text(rpc("eth_call", List.of(Map.of("to", properties.contractAddress(), "data", FunctionEncoder.encode(function)), "latest"), null));
		return decode(() -> {
			List<Type> decoded = FunctionReturnDecoder.decode(result, function.getOutputParameters());
			if (decoded.size() != function.getOutputParameters().size()) throw new TransientChainException("BAD_RESPONSE");
			return decoded;
		});
	}
	@Override public BigInteger minterBalanceWei() { ready(); return balance(); }
	private BigInteger balance() { return quantity(rpc("eth_getBalance", List.of(minterAddress(), "latest"), null)); }
	@Override public long latestBlock() { ready(); return decode(() -> quantity(rpc("eth_blockNumber", List.of(), null)).longValueExact()); }
	@Override public boolean hasBadge(String owner, String badgeCode) {
		requireEnabled(); address(owner); code(badgeCode);
		return (Boolean) call(new Function("has", List.of(new Address(owner), new Utf8String(badgeCode)), List.of(new TypeReference<Bool>() {}))).getFirst().getValue();
	}
	@Override public Optional<BigInteger> tokenIdOf(String owner, String badgeCode) {
		requireEnabled(); address(owner); code(badgeCode);
		BigInteger id = (BigInteger) call(new Function("tokenIdOf", List.of(new Address(owner), new Utf8String(badgeCode)), List.of(new TypeReference<Uint256>() {}))).getFirst().getValue();
		return id.signum() == 0 ? Optional.empty() : Optional.of(id);
	}
	@Override public List<BigInteger> tokensOf(String owner) {
		requireEnabled(); address(owner);
		var values = (DynamicArray<?>) call(new Function("tokensOfOwner", List.of(new Address(owner)), List.of(new TypeReference<DynamicArray<Uint256>>() {}))).getFirst();
		return values.getValue().stream().map(value -> (BigInteger) value.getValue()).toList();
	}
	@Override public SentTx sendMint(String owner, String badgeCode) {
		requireEnabled(); address(owner); code(badgeCode);
		if (new BigInteger(owner.substring(2), 16).signum() == 0) throw new PermanentChainException("INVALID_INPUT");
		return send(new Function("mint", List.of(new Address(owner), new Utf8String(badgeCode)), List.of()));
	}
	@Override public SentTx sendBurn(BigInteger tokenId) {
		requireEnabled();
		if (tokenId == null || tokenId.signum() < 0 || tokenId.bitLength() > 256) throw new PermanentChainException("INVALID_INPUT");
		return send(new Function("burn", List.of(new Uint256(tokenId)), List.of()));
	}
	private SentTx send(Function function) {
		ready();
		String data = FunctionEncoder.encode(function);
		BigInteger estimate = quantity(rpc("eth_estimateGas", List.of(Map.of("from", minterAddress(), "to", properties.contractAddress(), "data", data)), null));
		BigInteger gas = estimate.multiply(BigInteger.valueOf(12)).add(BigInteger.valueOf(9)).divide(BigInteger.TEN);
		if (gas.compareTo(BigInteger.valueOf(properties.gasLimitCap())) > 0) throw new PermanentChainException("GAS_LIMIT_CAP");
		BigInteger priority = quantity(rpc("eth_maxPriorityFeePerGas", List.of(), null));
		BigInteger base = quantity(rpc("eth_getBlockByNumber", List.of("latest", false), null).get("baseFeePerGas"));
		BigInteger cap = properties.maxFeePerGasGwei().movePointRight(9).toBigInteger();
		if (cap.compareTo(base.add(priority)) < 0) throw new TransientChainException("FEE_CAP_EXCEEDED");
		BigInteger maxFee = base.multiply(BigInteger.TWO).add(priority).min(cap);
		priority = priority.min(maxFee);
		if (balance().compareTo(gas.multiply(maxFee)) < 0) throw new TransientChainException("INSUFFICIENT_FUNDS");
		BigInteger nonce = quantity(rpc("eth_getTransactionCount", List.of(minterAddress(), "pending"), null));
		byte[] signed;
		try {
			RawTransaction tx = RawTransaction.createTransaction(properties.chainId(), nonce, gas, properties.contractAddress(), BigInteger.ZERO, data, priority, maxFee);
			signed = TransactionEncoder.signMessage(tx, keys.credentials().orElseThrow());
		} catch (RuntimeException e) { throw new PermanentChainException("INVALID_INPUT"); }
		String hash = Numeric.toHexString(Hash.sha3(signed));
		String returned;
		try {
			returned = text(rpc("eth_sendRawTransaction", List.of(Numeric.toHexString(signed)), hash));
			if (!returned.matches("0x[0-9a-fA-F]{64}")) throw new TransientChainException("BAD_RESPONSE");
		} catch (TransientChainException e) {
			if (Set.of("TIMEOUT", "RPC_UNAVAILABLE", "BAD_RESPONSE").contains(e.reason()))
				throw new TransientChainException(e.reason(), hash);
			throw e;
		}
		if (!hash.equalsIgnoreCase(returned)) log.warn("Chain hash mismatch; using local txHash={} chainId={}", hash, properties.chainId());
		log.info("Chain sent txHash={} nonce={} chainId={}", hash, nonce, properties.chainId());
		return new SentTx(hash, nonce);
	}
	@Override public Optional<TxReceipt> receipt(String txHash) {
		requireEnabled();
		if (txHash == null || !txHash.matches("0x[0-9a-fA-F]{64}")) throw new PermanentChainException("INVALID_INPUT");
		ready();
		JsonNode result = rpc("eth_getTransactionReceipt", List.of(txHash), null);
		if (result.isNull()) return Optional.empty();
		return decode(() -> {
			BigInteger status = quantity(result.get("status"));
			if (!status.equals(BigInteger.ZERO) && !status.equals(BigInteger.ONE)) throw new TransientChainException("BAD_RESPONSE");
			long block = quantity(result.get("blockNumber")).longValueExact();
			long confirmations = Math.max(0, latestBlock() - block + 1);
			BigInteger issued = null, burned = null;
			String to = null, badgeCode = null;
			if (!result.path("logs").isArray()) throw new TransientChainException("BAD_RESPONSE");
			for (JsonNode entry : result.get("logs")) {
				if (!properties.contractAddress().equalsIgnoreCase(entry.path("address").asString(""))) continue;
				JsonNode topics = entry.path("topics");
				String topic = topics.path(0).asString("");
				if (Hash.sha3String(ISSUED).equalsIgnoreCase(topic)) {
					if (topics.size() != 3) throw new TransientChainException("BAD_RESPONSE");
					to = ((Address) FunctionReturnDecoder.decodeIndexedValue(text(topics.get(1)), new TypeReference<Address>() {})).getValue();
					issued = ((Uint256) FunctionReturnDecoder.decodeIndexedValue(text(topics.get(2)), new TypeReference<Uint256>() {})).getValue();
					var outputs = new Function("", List.of(), List.of(new TypeReference<Utf8String>() {}, new TypeReference<Uint64>() {}));
					var decoded = FunctionReturnDecoder.decode(text(entry.get("data")), outputs.getOutputParameters());
					if (decoded.size() != 2) throw new TransientChainException("BAD_RESPONSE");
					badgeCode = (String) decoded.getFirst().getValue();
				} else if (Hash.sha3String(BURNED).equalsIgnoreCase(topic)) {
					if (topics.size() != 2) throw new TransientChainException("BAD_RESPONSE");
					burned = ((Uint256) FunctionReturnDecoder.decodeIndexedValue(text(topics.get(1)), new TypeReference<Uint256>() {})).getValue();
				}
			}
			return Optional.of(new TxReceipt(status.signum() == 1 ? TxStatus.SUCCESS : TxStatus.REVERTED, block, confirmations, issued, to, badgeCode, burned));
		});
	}
}
