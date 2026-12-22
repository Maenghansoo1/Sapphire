package com.sapphire.hawe.dev.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/** 개발자 도구(/api/dev/**)는 hawe.dev.enabled=true 일 때만 열린다. 운영 서버 기본값은 꺼짐. */
class DevEndpointGateTests {

	@Nested
	@SpringBootTest(properties = "hawe.dev.enabled=false")
	@AutoConfigureMockMvc
	@DirtiesContext // 이 테스트만 쓰는 설정이라 끝나면 닫는다(DB 연결이 쌓여 Too many connections 방지)
	class WhenDisabled {
		@Autowired MockMvc mvc;

		@Test
		void devEndpointsAreRejectedWhenDisabled() throws Exception {
			mvc.perform(get("/api/dev/status")).andExpect(status().isUnauthorized());
			mvc.perform(post("/api/dev/login-as").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":1}"))
				.andExpect(status().isUnauthorized());
			mvc.perform(post("/api/dev/reset")).andExpect(status().isUnauthorized());
		}
	}

	@Nested
	@SpringBootTest(properties = "hawe.dev.enabled=true")
	@AutoConfigureMockMvc
	@DirtiesContext // 이 테스트만 쓰는 설정이라 끝나면 닫는다(DB 연결이 쌓여 Too many connections 방지)
	class WhenEnabled {
		@Autowired MockMvc mvc;

		@Test
		void devEndpointsOpenWithoutLogin() throws Exception {
			mvc.perform(get("/api/dev/status")).andExpect(status().isOk())
				.andExpect(jsonPath("$.offsetActive").exists());
		}
	}
}
