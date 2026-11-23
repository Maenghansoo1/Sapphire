package com.sapphire.hawe.global.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "hawe.chain")
public record ChainProperties(@DefaultValue("false") boolean enabled, String metadataBaseUrl) {
	@ConstructorBinding
	public ChainProperties {
		metadataBaseUrl = metadataBaseUrl == null || metadataBaseUrl.isBlank()
				? "http://localhost:8080" : metadataBaseUrl.strip();
		while (metadataBaseUrl.endsWith("/")) metadataBaseUrl = metadataBaseUrl.substring(0, metadataBaseUrl.length() - 1);
		if (!metadataBaseUrl.startsWith("http://") && !metadataBaseUrl.startsWith("https://"))
			throw new IllegalArgumentException("hawe.chain.metadata-base-url 은 http(s) 주소여야 함");
	}

	public ChainProperties(boolean enabled) {
		this(enabled, null);
	}
}
