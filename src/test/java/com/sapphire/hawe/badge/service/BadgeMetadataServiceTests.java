package com.sapphire.hawe.badge.service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import com.sapphire.hawe.badge.domain.BadgeCatalog;
import com.sapphire.hawe.global.config.ChainProperties;

class BadgeMetadataServiceTests {
	private final BadgeMetadataService service = new BadgeMetadataService(
			new ChainProperties(false, "https://badges.example.com/"));

	@Test
	void everyCatalogBadgeHasStablePublicMetadataAndValidSvg() throws Exception {
		assertEquals(13, BadgeCatalog.all().size());
		for (var badge : BadgeCatalog.all()) {
			var metadata = service.metadata(badge.code() + ".json").orElseThrow();
			assertEquals(java.util.Set.of("name", "description", "image", "attributes"), metadata.keySet());
			assertEquals(badge.nameKo(), metadata.get("name"));
			assertEquals(badge.descriptionKo(), metadata.get("description"));
			assertEquals("https://badges.example.com/badges/img/" + badge.imageKey() + ".svg",
					metadata.get("image"));
			assertEquals(List.of(Map.of("trait_type", "tier", "value", badge.tier().name())),
					metadata.get("attributes"));
			assertEquals(metadata, service.metadata(badge.code() + ".json").orElseThrow());
			String svg = service.imageSvg(badge.imageKey() + ".svg").orElseThrow();
			var factory = DocumentBuilderFactory.newInstance();
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			var root = factory.newDocumentBuilder().parse(new InputSource(new StringReader(svg)))
					.getDocumentElement();
			assertEquals("svg", root.getTagName());
			assertEquals(badge.nameKo(), root.getElementsByTagName("title").item(0).getTextContent());
			assertTrue(svg.contains("<!-- 임시"));
		}
	}

	@Test
	void invalidNamesAreRejectedAndTierColorsDiffer() {
		for (String file : List.of("UNKNOWN.json", "streak_7.json", "STREAK_7.JSON",
				"STREAK_7.json.bak", "STREAK_7", ".json"))
			assertTrue(service.metadata(file).isEmpty(), file);
		for (String file : List.of("UNKNOWN.svg", "STREAK_7.svg", "../streak_7.svg",
				"streak_7.SVG", "streak_7.svg.bak"))
			assertTrue(service.imageSvg(file).isEmpty(), file);
		String common = service.imageSvg("first_submission.svg").orElseThrow();
		String rare = service.imageSvg("submissions_50.svg").orElseThrow();
		String epic = service.imageSvg("submissions_100.svg").orElseThrow();
		assertNotEquals(common, rare);
		assertNotEquals(rare, epic);
		assertTrue(common.contains("#64748b"));
		assertTrue(rare.contains("#2563eb"));
		assertTrue(epic.contains("#9333ea"));
		assertEquals("A&amp;B &lt;C&gt; &quot; &apos;",
				BadgeMetadataService.xmlEscape("A&B <C> \" '"));
	}
}
