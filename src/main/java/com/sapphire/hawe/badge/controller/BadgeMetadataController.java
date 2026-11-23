package com.sapphire.hawe.badge.controller;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.sapphire.hawe.badge.service.BadgeMetadataService;
import com.sapphire.hawe.global.exception.BusinessException;
import com.sapphire.hawe.global.exception.CommonErrorCode;

@RestController
public class BadgeMetadataController {
	private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofHours(1)).cachePublic();
	private static final MediaType JSON = new MediaType("application", "json", StandardCharsets.UTF_8);
	private static final MediaType SVG = new MediaType("image", "svg+xml", StandardCharsets.UTF_8);
	private final BadgeMetadataService metadata;

	public BadgeMetadataController(BadgeMetadataService metadata) {
		this.metadata = metadata;
	}

	@GetMapping("/badges/meta/{file}")
	public ResponseEntity<Map<String, Object>> metadata(@PathVariable String file) {
		return ResponseEntity.ok().cacheControl(CACHE).contentType(JSON)
				.body(metadata.metadata(file).orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND)));
	}

	@GetMapping("/badges/img/{file}")
	public ResponseEntity<String> image(@PathVariable String file) {
		return ResponseEntity.ok().cacheControl(CACHE).contentType(SVG)
				.body(metadata.imageSvg(file).orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND)));
	}
}
