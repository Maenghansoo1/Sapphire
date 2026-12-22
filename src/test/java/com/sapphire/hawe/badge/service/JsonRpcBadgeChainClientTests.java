package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.ChainProperties;
import java.math.*;
import java.net.SocketTimeoutException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.*;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.*;
import org.springframework.web.client.*;
import org.web3j.abi.*;
import org.web3j.abi.datatypes.*;
import org.web3j.abi.datatypes.generated.*;
import org.web3j.crypto.*;
import org.web3j.crypto.transaction.type.Transaction1559;
import org.web3j.utils.Numeric;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ExtendWith(OutputCaptureExtension.class)
class JsonRpcBadgeChainClientTests {
	static final String CONTRACT = "0x0000000000000000000000000000000000000010";
	static final String OWNER = "0x0000000000000000000000000000000000000020";
	static final String URL = "https://rpc.example.test/v2/SECRET?key=hidden";
	static final Credentials KEY = Credentials.create(BigInteger.ONE.toString(16));
	final ObjectMapper json = new ObjectMapper();
	MockRestServiceServer server;
	JsonRpcBadgeChainClient client;
	long id;
	static ChainProperties properties(boolean enabled, String url, long gasCap, BigDecimal feeCap) {
		return new ChainProperties(enabled, null, url, 31337L, CONTRACT, null, null, gasCap, feeCap, null, null);
	}
	@BeforeEach void setup() { setup(properties(true, URL, 500000, BigDecimal.ONE), () -> Optional.of(KEY)); }
	void setup(ChainProperties p, MinterKeyProvider keys) {
		var builder = RestClient.builder(); server = MockRestServiceServer.bindTo(builder).build();
		client = new JsonRpcBadgeChainClient(p, keys, json, builder.build()); id = 0;
	}
	@AfterEach void verify() { server.verify(); }
	ResponseActions request(String method) {
		long expectedId = ++id;
		return server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST)).andExpect(request -> {
			JsonNode body = json.readTree(((MockClientHttpRequest) request).getBodyAsString());
			assertEquals("2.0", body.get("jsonrpc").asString());
			assertEquals(expectedId, body.get("id").asLong());
			assertEquals(method, body.get("method").asString());
		});
	}
	void result(String method, Object value) {
		request(method).andRespond(withSuccess(json.writeValueAsString(new LinkedHashMap<>() {{ put("jsonrpc", "2.0"); put("id", id); put("result", value); }}), MediaType.APPLICATION_JSON));
	}
	void error(String method, String message, Object data) {
		request(method).andRespond(withSuccess(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id,
				"error", Map.of("code", -32000, "message", message, "data", data))), MediaType.APPLICATION_JSON));
	}
	void chain() { result("eth_chainId", "0x7a69"); }
	void fees(String estimate, String priority, String base) {
		result("eth_estimateGas", estimate); result("eth_maxPriorityFeePerGas", priority);
		result("eth_getBlockByNumber", Map.of("baseFeePerGas", base));
	}
	void sendPrefix() {
		chain(); fees("0x5209", "0x5f5e100", "0x1dcd6500"); // 21001, 0.1 gwei, 0.5 gwei; maxFee clamps to 1 gwei
		result("eth_getBalance", "0xde0b6b3a7640000"); result("eth_getTransactionCount", "0x7");
	}
	static String abi(Type... values) { return FunctionEncoder.encodeConstructor(Arrays.asList(values)); }
	static String word(BigInteger value) { return Numeric.toHexStringWithPrefixZeroPadded(value, 64); }
	static void reason(String expected, Class<? extends ChainException> type, Runnable action) {
		assertEquals(expected, assertThrows(type, action::run).reason());
	}

	@Test void disabledAndInvalidInputsNeverCallHttp() {
		for (var p : List.of(properties(false, URL, 500000, BigDecimal.ONE), properties(true, null, 500000, BigDecimal.ONE))) {
			setup(p, () -> Optional.of(KEY)); assertFalse(client.enabled());
			reason("DISABLED", TransientChainException.class, client::latestBlock);
			reason("DISABLED", TransientChainException.class, client::minterBalanceWei);
			reason("DISABLED", TransientChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION")); server.verify();
		}
		setup(properties(true, URL, 500000, BigDecimal.ONE), Optional::empty);
		assertFalse(client.enabled()); assertNull(client.minterAddress());
		reason("DISABLED", TransientChainException.class, () -> client.tokensOf(OWNER));
	}
	@Test void rejectsInvalidArgumentsWithoutHttp() {
		reason("INVALID_INPUT", PermanentChainException.class, () -> client.hasBadge("bad", "FIRST_SUBMISSION"));
		for (String code : List.of("first", "A".repeat(41))) {
			reason("INVALID_INPUT", PermanentChainException.class, () -> client.sendMint(OWNER, code));
			reason("INVALID_INPUT", PermanentChainException.class, () -> client.tokenIdOf(OWNER, code));
		}
		reason("INVALID_INPUT", PermanentChainException.class, () -> client.receipt("bad"));
		reason("INVALID_INPUT", PermanentChainException.class, () -> client.sendBurn(BigInteger.valueOf(-1)));
	}
	@Test void checksChainAndCachesOnlySuccess() {
		result("eth_chainId", "0x1"); result("eth_chainId", "0x7a69"); result("eth_blockNumber", "0xa"); result("eth_blockNumber", "0xb");
		reason("CHAIN_ID_MISMATCH", TransientChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION"));
		assertEquals(10, client.latestBlock()); assertEquals(11, client.latestBlock());
	}
	@Test void signsTypeTwoTransactionAndReturnsLocalHash(CapturedOutput output) {
		sendPrefix(); var raw = new AtomicReference<String>();
		request("eth_sendRawTransaction").andExpect(request -> {
			String encoded = json.readTree(((MockClientHttpRequest) request).getBodyAsString()).get("params").get(0).asString(); raw.set(encoded);
			RawTransaction tx = TransactionDecoder.decode(encoded);
			assertTrue(encoded.startsWith("0x02")); assertEquals(CONTRACT, tx.getTo());
			assertEquals(BigInteger.valueOf(7), tx.getNonce()); assertEquals(BigInteger.valueOf(25202), tx.getGasLimit());
			var typed = (Transaction1559) tx.getTransaction(); assertEquals(31337, typed.getChainId());
			assertEquals(BigInteger.valueOf(1000000000), typed.getMaxFeePerGas());
			assertEquals(BigInteger.valueOf(100000000), typed.getMaxPriorityFeePerGas());
			String data = FunctionEncoder.encode(new Function("mint", List.of(new Address(OWNER), new Utf8String("FIRST_SUBMISSION")), List.of()));
			assertEquals(Numeric.cleanHexPrefix(data), Numeric.cleanHexPrefix(tx.getData()));
		}).andRespond(request -> withSuccess(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id, "result", Hash.sha3(raw.get()))), MediaType.APPLICATION_JSON).createResponse(request));
		SentTx tx = client.sendMint(OWNER, "FIRST_SUBMISSION");
		assertEquals(Hash.sha3(raw.get()), tx.txHash()); assertEquals(BigInteger.valueOf(7), tx.nonce());
		assertFalse(output.getAll().contains(raw.get())); assertFalse(output.getAll().contains("SECRET"));
	}
	@Test void blocksGasFeeAndBalanceLimitsBeforeSending() {
		chain(); result("eth_estimateGas", "0x7a120");
		reason("GAS_LIMIT_CAP", PermanentChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION"));
		server.verify(); setup(); chain(); fees("0x5208", "0x3b9aca00", "0x1");
		reason("FEE_CAP_EXCEEDED", TransientChainException.class, () -> client.sendBurn(BigInteger.ONE));
		server.verify(); setup(); chain(); fees("0x5208", "0x1", "0x1"); result("eth_getBalance", "0x0");
		reason("INSUFFICIENT_FUNDS", TransientChainException.class, () -> client.sendBurn(BigInteger.ONE));
	}
	@Test void mapsAllContractSelectorsAndProviderErrorsSafely() {
		for (var entry : JsonRpcBadgeChainClient.ERRORS.entrySet()) {
			setup(); chain(); error("eth_estimateGas", "execution reverted https://rpc/SECRET", Map.of("data", JsonRpcBadgeChainClient.selector(entry.getKey())));
			var exception = assertThrows(PermanentChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION"));
			assertEquals(entry.getValue(), exception.reason()); assertFalse(exception.toString().contains("SECRET")); assertNull(exception.getCause()); server.verify();
		}
		for (var entry : Map.of("execution reverted SECRET", "REVERTED", "nonce too low", "NONCE_CONFLICT",
				"replacement transaction underpriced", "NONCE_CONFLICT", "insufficient funds", "INSUFFICIENT_FUNDS", "other", "RPC_ERROR").entrySet()) {
			setup(); chain(); error("eth_estimateGas", entry.getKey(), "");
			ChainException exception = assertThrows(ChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION"));
			assertEquals(entry.getValue(), exception.reason());
			assertEquals(entry.getValue().equals("REVERTED"), exception instanceof PermanentChainException); server.verify();
		}
	}
	@Test void rateLimitCodesAndMessagesAreTransientWithoutChangingOtherPriorities() {
		for (var entry : Map.of(-32005, "provider capacity", -32000, "rate limit exceeded",
				-32603, "too many requests", -32602, "daily limit exceeded").entrySet()) {
			setup(); chain();
			request("eth_blockNumber").andRespond(withSuccess(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id,
					"error", Map.of("code", entry.getKey(), "message", entry.getValue()))), MediaType.APPLICATION_JSON));
			reason("RATE_LIMITED", TransientChainException.class, client::latestBlock); server.verify();
		}
	}
	@Test void onlyExplicitRevertsUseSelectorDataAndTransientReasonsTakePriority() {
		String hash = word(BigInteger.ONE);
		String issued = JsonRpcBadgeChainClient.selector("AlreadyIssued(address,string)") + abi(new Address(OWNER), new Utf8String("FIRST_SUBMISSION"));
		String denied = JsonRpcBadgeChainClient.selector("AccessControlUnauthorizedAccount(address,bytes32)") + abi(new Address(OWNER), new Bytes32(new byte[32]));
		Object[][] cases = {
			{ -32000, "nonce too low", Map.of("txHash", hash), "NONCE_CONFLICT", false },
			{ -32603, "internal error", hash, "RPC_ERROR", false },
			{ 3, "execution reverted", issued, "ALREADY_ISSUED", true },
			{ 3, "custom failure", issued, "ALREADY_ISSUED", true },
			{ -32603, "Error: VM Exception while processing transaction: reverted with custom error SECRET", Map.of("message", "SECRET", "data", denied), "NOT_MINTER", true },
			{ -32000, "insufficient funds for gas * price + value", "0x", "INSUFFICIENT_FUNDS", false },
			{ 3, "insufficient funds execution reverted", issued, "INSUFFICIENT_FUNDS", false },
			{ 3, "nonce too high execution reverted", issued, "NONCE_CONFLICT", false },
			{ 3, "execution reverted", Map.of("txHash", issued), "REVERTED", true },
			{ 3, "execution reverted", Map.of("data", Map.of("data", issued)), "REVERTED", true },
			{ 3, "execution reverted", issued + "a", "REVERTED", true },
			{ 3, "execution reverted", "0x1234", "REVERTED", true },
			{ 3, "execution reverted", "0xzzzzzzzz", "REVERTED", true },
			{ 3, "execution reverted", "0x12345678", "REVERTED", true }
		};
		for (Object[] test : cases) {
			setup(); chain();
			request("eth_estimateGas").andRespond(withSuccess(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id,
					"error", Map.of("code", test[0], "message", test[1], "data", test[2]))), MediaType.APPLICATION_JSON));
			var failure = assertThrows(ChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION"));
			assertEquals(test[3], failure.reason()); assertEquals(test[4], failure instanceof PermanentChainException);
			assertFalse(failure.toString().contains("SECRET")); assertNull(failure.getCause()); server.verify();
		}
	}
	@Test void parsesHttp400RpcErrorsWithoutLeakingBodies(CapturedOutput output) {
		chain();
		request("eth_estimateGas").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
				.body(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id, "error", Map.of("code", 3,
						"message", "execution reverted SECRET", "data", JsonRpcBadgeChainClient.selector("AlreadyIssued(address,string)"))))));
		reason("ALREADY_ISSUED", PermanentChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION")); server.verify();
		setup(); chain(); request("eth_estimateGas").andRespond(withStatus(HttpStatus.BAD_REQUEST).body("broken SECRET"));
		reason("RPC_ERROR", TransientChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION")); server.verify();
		setup(); sendPrefix();
		request("eth_sendRawTransaction").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
				.body(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id, "error", Map.of("code", -32000, "message", "already known SECRET")))));
		assertTrue(client.sendMint(OWNER, "FIRST_SUBMISSION").txHash().matches("0x[0-9a-f]{64}"));
		assertFalse(output.getAll().contains("SECRET"));
	}
	@Test void mapsHttpFailuresAndBrokenJson() {
		for (int status : List.of(401, 403, 429, 503)) {
			setup(); request("eth_chainId").andRespond(withStatus(HttpStatusCode.valueOf(status)).body("SECRET"));
			reason(status < 429 ? "RPC_AUTH" : status == 429 ? "RATE_LIMITED" : "RPC_UNAVAILABLE", TransientChainException.class, client::latestBlock); server.verify();
		}
		setup(); request("eth_chainId").andRespond(withSuccess("{broken SECRET", MediaType.APPLICATION_JSON));
		reason("BAD_RESPONSE", TransientChainException.class, client::latestBlock);
	}
	@Test void preservesHashAfterTimeoutAndAcceptsAlreadyKnown(CapturedOutput output) {
		sendPrefix(); request("eth_sendRawTransaction").andRespond(request -> { throw new ResourceAccessException("SECRET raw payload", new SocketTimeoutException("SECRET")); });
		var exception = assertThrows(TransientChainException.class, () -> client.sendMint(OWNER, "FIRST_SUBMISSION"));
		assertEquals("TIMEOUT", exception.reason()); assertTrue(exception.possibleTxHash().orElseThrow().matches("0x[0-9a-f]{64}"));
		assertFalse(exception.toString().contains("SECRET")); assertNull(exception.getCause()); server.verify();
		setup(); sendPrefix(); error("eth_sendRawTransaction", "ALREADY KNOWN", "");
		assertEquals(exception.possibleTxHash().orElseThrow(), client.sendMint(OWNER, "FIRST_SUBMISSION").txHash());
		assertFalse(output.getAll().contains("SECRET"));
	}
	@Test void decodesViewsIncludingZeroAndArrays() {
		chain(); result("eth_call", "0x" + abi(new Bool(true))); result("eth_call", "0x" + abi(new Uint256(0)));
		result("eth_call", "0x" + abi(new Uint256(7))); result("eth_call", "0x" + abi(new DynamicArray<>(Uint256.class, new Uint256(1), new Uint256(7))));
		assertTrue(client.hasBadge(OWNER, "FIRST_SUBMISSION")); assertTrue(client.tokenIdOf(OWNER, "FIRST_SUBMISSION").isEmpty());
		assertEquals(BigInteger.valueOf(7), client.tokenIdOf(OWNER, "FIRST_SUBMISSION").orElseThrow());
		assertEquals(List.of(BigInteger.ONE, BigInteger.valueOf(7)), client.tokensOf(OWNER));
	}
	@Test void readsReceiptEventsOnlyFromConfiguredContract() {
		String hash = word(BigInteger.ONE);
		Map<String, Object> issued = Map.of("address", CONTRACT, "topics", List.of(Hash.sha3String(JsonRpcBadgeChainClient.ISSUED), word(new BigInteger(OWNER.substring(2), 16)), word(BigInteger.valueOf(7))),
				"data", "0x" + abi(new Utf8String("FIRST_SUBMISSION"), new Uint64(100)));
		Map<String, Object> foreign = new HashMap<>(issued); foreign.put("address", OWNER);
		foreign.put("topics", List.of(Hash.sha3String(JsonRpcBadgeChainClient.ISSUED), word(BigInteger.ONE), word(BigInteger.valueOf(99))));
		chain(); result("eth_getTransactionReceipt", Map.of("status", "0x1", "blockNumber", "0xa", "logs", List.of(issued, foreign))); result("eth_blockNumber", "0xc");
		TxReceipt receipt = client.receipt(hash).orElseThrow();
		assertEquals(TxStatus.SUCCESS, receipt.status()); assertEquals(3, receipt.confirmations());
		assertEquals(BigInteger.valueOf(7), receipt.issuedTokenId()); assertEquals(OWNER, receipt.issuedTo()); assertEquals("FIRST_SUBMISSION", receipt.issuedBadgeCode());
	}
	@Test void handlesPendingRevertedAndBurnedReceipts() {
		chain(); result("eth_getTransactionReceipt", null);
		result("eth_getTransactionReceipt", Map.of("status", "0x0", "blockNumber", "0xa", "logs", List.of())); result("eth_blockNumber", "0x9");
		result("eth_getTransactionReceipt", Map.of("status", "0x1", "blockNumber", "0xa", "logs", List.of(Map.of("address", CONTRACT,
				"topics", List.of(Hash.sha3String(JsonRpcBadgeChainClient.BURNED), word(BigInteger.ONE)), "data", "0x")))); result("eth_blockNumber", "0xb");
		assertTrue(client.receipt(word(BigInteger.ONE)).isEmpty());
		TxReceipt reverted = client.receipt(word(BigInteger.ONE)).orElseThrow(); assertEquals(TxStatus.REVERTED, reverted.status()); assertEquals(0, reverted.confirmations());
		assertEquals(BigInteger.ONE, client.receipt(word(BigInteger.ONE)).orElseThrow().burnedTokenId());
	}
	@Test void abiResourceMatchesRepositoryAndAllUsedSignatures() throws Exception {
		byte[] resource;
		try (var input = getClass().getResourceAsStream("/chain/HaweBadge.abi.json")) { assertNotNull(input); resource = input.readAllBytes(); }
		Set<String> signatures = new HashSet<>();
		for (JsonNode entry : json.readTree(resource)) {
			if (!entry.has("name")) continue;
			List<String> types = new ArrayList<>(); for (JsonNode parameter : entry.path("inputs")) types.add(parameter.get("type").asString());
			signatures.add(entry.get("name").asString() + "(" + String.join(",", types) + ")");
		}
		for (String signature : JsonRpcBadgeChainClient.FUNCTIONS) {
			assertTrue(signatures.contains(signature)); assertEquals(Hash.sha3String(signature).substring(0, 10), JsonRpcBadgeChainClient.selector(signature));
		}
		for (String signature : JsonRpcBadgeChainClient.ERRORS.keySet()) assertTrue(signatures.contains(signature));
		assertTrue(signatures.contains(JsonRpcBadgeChainClient.ISSUED)); assertTrue(signatures.contains(JsonRpcBadgeChainClient.BURNED));
		Path source = Path.of("chain/abi/HaweBadge.json"); Assumptions.assumeTrue(Files.exists(source)); assertArrayEquals(Files.readAllBytes(source), resource);
	}
}
