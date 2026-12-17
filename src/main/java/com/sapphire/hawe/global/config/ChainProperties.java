package com.sapphire.hawe.global.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;

@ConfigurationProperties(prefix = "hawe.chain")
public record ChainProperties(@DefaultValue("false") boolean enabled, String metadataBaseUrl,
		String rpcUrl, Long chainId, String contractAddress, String explorerBaseUrl,
		Integer confirmations, Long gasLimitCap, BigDecimal maxFeePerGasGwei,
		Duration connectTimeout, Duration readTimeout) {
	@ConstructorBinding
	public ChainProperties {
		metadataBaseUrl = metadataBaseUrl == null || metadataBaseUrl.isBlank()
				? "http://localhost:8080" : metadataBaseUrl.strip();
		while (metadataBaseUrl.endsWith("/")) metadataBaseUrl = metadataBaseUrl.substring(0, metadataBaseUrl.length() - 1);
		if (!metadataBaseUrl.startsWith("http://") && !metadataBaseUrl.startsWith("https://"))
			throw new IllegalArgumentException("hawe.chain.metadata-base-url 은 http(s) 주소여야 함");
		rpcUrl = clean(rpcUrl);
		contractAddress = clean(contractAddress);
		explorerBaseUrl = clean(explorerBaseUrl);
		if (rpcUrl != null) {
			try {
				URI uri = URI.create(rpcUrl);
				if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null)
					throw new IllegalArgumentException();
			} catch (IllegalArgumentException e) { throw new IllegalArgumentException("Invalid hawe.chain.rpc-url"); }
		}
		if (contractAddress != null && !contractAddress.matches("0x[0-9a-fA-F]{40}"))
			throw new IllegalArgumentException("Invalid hawe.chain.contract-address");
		confirmations = confirmations == null ? 2 : confirmations;
		gasLimitCap = gasLimitCap == null ? 500000L : gasLimitCap;
		maxFeePerGasGwei = maxFeePerGasGwei == null ? BigDecimal.ONE : maxFeePerGasGwei;
		connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
		readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
		if (confirmations < 1 || gasLimitCap < 21000 || maxFeePerGasGwei.signum() <= 0
				|| connectTimeout.isNegative() || connectTimeout.isZero() || readTimeout.isNegative() || readTimeout.isZero())
			throw new IllegalArgumentException("Invalid hawe.chain limits or timeouts");
	}

	public ChainProperties(boolean enabled) {
		this(enabled, null);
	}
	public ChainProperties(boolean enabled, String metadataBaseUrl) {
		this(enabled, metadataBaseUrl, null, null, null, null, null, null, null, null, null);
	}
	public boolean usable() {
		return enabled && rpcUrl != null && chainId != null && chainId > 0 && contractAddress != null;
	}
	private static String clean(String value) { return value == null || value.isBlank() ? null : value.strip(); }
	public static String maskRpcUrl(String value) {
		if (value == null || value.isBlank()) return "(unset)";
		try {
			URI uri = URI.create(value);
			if (uri.getHost() == null) return "(invalid)";
			return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort()) + "/***";
		} catch (IllegalArgumentException e) { return "(invalid)"; }
	}
	@Override public String toString() {
		return "ChainProperties[enabled=" + enabled + ", chainId=" + chainId + ", rpcUrl=" + maskRpcUrl(rpcUrl) + "]";
	}
}
