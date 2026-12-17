package com.sapphire.hawe.badge.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.sapphire.hawe.badge.domain.BadgeCatalog;
import com.sapphire.hawe.badge.domain.BadgeDefinition;
import com.sapphire.hawe.global.config.ChainProperties;

@Service
public class BadgeMetadataService {
	private final ChainProperties chain;

	public BadgeMetadataService(ChainProperties chain) {
		this.chain = chain;
	}

	public Optional<Map<String, Object>> metadata(String file) {
		if (file == null || !file.endsWith(".json")) return Optional.empty();
		return BadgeCatalog.byCode(file.substring(0, file.length() - 5)).map(badge -> Map.of(
				"name", badge.nameKo(),
				"description", badge.descriptionKo(),
				"image", chain.metadataBaseUrl() + "/badges/img/" + badge.imageKey() + ".svg",
				"attributes", List.of(Map.of("trait_type", "tier", "value", badge.tier().name()))));
	}

	public Optional<String> imageSvg(String file) {
		if (file == null || !file.endsWith(".svg")) return Optional.empty();
		String imageKey = file.substring(0, file.length() - 4);
		return BadgeCatalog.all().stream().filter(badge -> badge.imageKey().equals(imageKey))
				.findFirst().map(this::svg);
	}

	private String svg(BadgeDefinition badge) {
		// Only catalog image keys can reach this resource path.
		var resource = new ClassPathResource("badges/img/" + badge.imageKey() + ".svg");
		if (resource.exists()) {
			try (var input = resource.getInputStream()) {
				return new String(input.readAllBytes(), StandardCharsets.UTF_8);
			} catch (IOException error) {
				throw new IllegalStateException("Badge image could not be read", error);
			}
		}
		String color = switch (badge.tier()) {
			case COMMON -> "#64748b";
			case RARE -> "#2563eb";
			case EPIC -> "#9333ea";
		};
		return """
				<?xml version="1.0" encoding="UTF-8"?>
				<!-- 임시: 디자인 에셋으로 교체 예정 -->
				<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" role="img">
				  <title>%s</title>
				  <path d="M76 153v85l52-27 52 27v-85" fill="%s"/>
				  <circle cx="128" cy="106" r="82" fill="%s"/>
				  <circle cx="128" cy="106" r="65" fill="none" stroke="#ffffff" stroke-width="6"/>
				  <path d="m128 62 12 28 30 2-23 19 7 29-26-16-26 16 7-29-23-19 30-2z" fill="#ffffff"/>
				</svg>
				""".formatted(xmlEscape(badge.nameKo()), color, color);
	}

	static String xmlEscape(String value) {
		return value.replace("&", "&amp;").replace("<", "&lt;")
				.replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
	}
}
