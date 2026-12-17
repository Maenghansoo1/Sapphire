package com.sapphire.hawe.badge.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class BadgeMetadataControllerTests {
	@Autowired MockMvc mvc;
	@Autowired ObjectMapper json;

	@Test
	void publicMetadataAndImageHaveStableHeadersAndOnlyCatalogFields() throws Exception {
		var result = mvc.perform(get("/badges/meta/STREAK_7.json"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith("application/json"))
			.andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("charset=UTF-8")))
			.andExpect(header().string("Cache-Control", org.hamcrest.Matchers.allOf(
					org.hamcrest.Matchers.containsString("public"),
					org.hamcrest.Matchers.containsString("max-age=3600"))))
			.andExpect(jsonPath("$.name").value("7일 연속"))
			.andExpect(jsonPath("$.image").value("http://localhost:8080/badges/img/streak_7.svg"))
			.andExpect(jsonPath("$.attributes[0].trait_type").value("tier"))
			.andReturn();
		var body = json.readTree(result.getResponse().getContentAsString());
		assertEquals(Set.of("name", "description", "image", "attributes"),
				Set.copyOf(body.propertyNames()));
		mvc.perform(get("/badges/img/streak_7.svg"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith("image/svg+xml"))
			.andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")))
			.andExpect(content().string(org.hamcrest.Matchers.containsString("<svg")));
		mvc.perform(get("/api/me/badges")).andExpect(status().isUnauthorized());
		mvc.perform(post("/badges/meta/STREAK_7.json")).andExpect(status().isUnauthorized());
		mvc.perform(get("/badges/meta/STREAK_7.json").header("Authorization", "Bearer invalid"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void invalidFilesAndTraversalNeverReturnResources() throws Exception {
		for (String path : new String[] {"/badges/meta/UNKNOWN.json", "/badges/meta/streak_7.json",
				"/badges/meta/STREAK_7.JSON", "/badges/meta/STREAK_7.json.bak",
				"/badges/img/UNKNOWN.svg", "/badges/img/STREAK_7.svg"})
			mvc.perform(get(path)).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		for (String path : new String[] {"/badges/img/..%2F..%2Fapplication.properties",
				"/badges/img/%2e%2e/x.svg", "/badges/meta/..%2Fx.json"}) {
			var response = mvc.perform(get(path)).andReturn().getResponse();
			assertNotEquals(200, response.getStatus(), path);
			assertFalse(response.getContentAsString().contains("hawe.admin.token"), path);
		}
	}
}
