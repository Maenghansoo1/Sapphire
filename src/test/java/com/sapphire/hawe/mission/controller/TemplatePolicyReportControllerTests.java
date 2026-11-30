package com.sapphire.hawe.mission.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 틀 선택 정책 리포트 (TODO_2/D5) — 실제 DB, 토큰 보호, 닫힌 미션 중 정책이 기록된 것만. */
@SpringBootTest(properties = "hawe.admin.token=test-admin-token")
@AutoConfigureMockMvc
@Transactional
class TemplatePolicyReportControllerTests {

    private static final String PATH = "/internal/experiments/template-policy";
    private static final String URL = PATH + "?from=2025-04-01&to=2025-04-30";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void hiddenWithoutTheRightToken() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get(URL).header("X-Admin-Token", "wrong")).andExpect(status().isNotFound());
        mvc.perform(get(PATH + "?from=어제").header("X-Admin-Token", "wrong")).andExpect(status().isNotFound());
        mvc.perform(get(URL).header("Authorization", "Bearer x")).andExpect(status().isUnauthorized());
    }

    @Test
    void validatesThePeriodAndFormat() throws Exception {
        for (String query : new String[] {"?to=2025-04-30", "?from=2025-04-30&to=2025-04-01", "?from=2025-01-01&to=2026-01-02",
                "?from=2025-04-01&to=2025-04-30&format=csv", "?from=4월&to=2025-04-30"})
            mvc.perform(get(PATH + query).header("X-Admin-Token", "test-admin-token"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void reportsClosedPolicyMissionsAsJsonAndMarkdown() throws Exception {
        // 주제 실험(B9)과 상관없이 센다 — 아래 미션은 모두 experiment_arm 이 NULL
        // 그룹 A: 4/5 무작위 PHOTO_NOW(2명 모두, p 0.25), 4/6 밴딧 TEXT_ACROSTIC(1명, p 0.5), 4/20 현재 미션
        // 그룹 B: 4/5 무작위 PHOTO_NOW(1명, p 0.25), 4/6 밴딧 PHOTO_NOW(2명 모두, p 0.04 → 가중치 20), 4/20 현재 미션
        // 그룹 C: 4/7 직접 지정, 4/8 정책 없음(D4 이전) — 개수만, 4/20 현재 미션(밴딧이어도 아직 열려 있어 빠짐)
        Long[] a = group();
        Long[] b = group();
        Long[] c = group();
        submit(mission(a[0], "2025-04-05", "PHOTO_NOW", "RANDOM", 0.25), a[1], a[2]);
        submit(mission(a[0], "2025-04-06", "TEXT_ACROSTIC", "BANDIT", 0.5), a[1]);
        mission(a[0], "2025-04-20", "PHOTO_NOW", "RANDOM", 0.25);
        submit(mission(b[0], "2025-04-05", "PHOTO_NOW", "RANDOM", 0.25), b[2]);
        submit(mission(b[0], "2025-04-06", "PHOTO_NOW", "BANDIT", 0.04), b[1], b[2]);
        mission(b[0], "2025-04-20", "PHOTO_NOW", "RANDOM", 0.25);
        submit(mission(c[0], "2025-04-07", "TEXT_REVIEW", "FORCED", null), c[1]);
        mission(c[0], "2025-04-08", "PHOTO_NOW", null, null);
        submit(mission(c[0], "2025-04-20", "PHOTO_NOW", "BANDIT", 0.5), c[1], c[2]);

        mvc.perform(get(URL).header("X-Admin-Token", "test-admin-token")).andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2025-04-01"))
                .andExpect(jsonPath("$.random.missions").value(2))
                .andExpect(jsonPath("$.random.eligible").value(4))
                .andExpect(jsonPath("$.random.submitted").value(3))
                .andExpect(jsonPath("$.random.participation").value(0.75))
                .andExpect(jsonPath("$.bandit.missions").value(2))
                .andExpect(jsonPath("$.bandit.participation").value(0.75))
                .andExpect(jsonPath("$.difference.differencePoints").value(0.0))
                .andExpect(jsonPath("$.paired.groups").value(2))          // A: 50 − 100 = −50, B: 100 − 50 = +50
                .andExpect(jsonPath("$.paired.meanDifferencePoints").value(0.0))
                .andExpect(jsonPath("$.paired.positive").value(1))
                .andExpect(jsonPath("$.paired.negative").value(1))
                .andExpect(jsonPath("$.ips.random.weightedParticipation").value(0.75))
                .andExpect(jsonPath("$.ips.bandit.weightedParticipation").value(0.9545))   // (2 × 0.5 + 20 × 1) / 22
                .andExpect(jsonPath("$.ips.bandit.clippedMissions").value(1))
                .andExpect(jsonPath("$.templateShare.bandit[0].template").value("PHOTO_NOW"))
                .andExpect(jsonPath("$.templateShare.bandit[1].template").value("TEXT_ACROSTIC"))
                .andExpect(jsonPath("$.templateShare.random[0].share").value(1.0))
                .andExpect(jsonPath("$.periods.bandit.first").value("2025-04-06"))
                .andExpect(jsonPath("$.unrecordedMissions").value(1))
                .andExpect(jsonPath("$.forcedMissions").value(1))
                .andExpect(jsonPath("$.underpowered").value(true))
                .andExpect(content().string(not(containsString("groupId"))))
                .andExpect(content().string(not(containsString("missionId"))));

        mvc.perform(get(URL + "&format=md").header("X-Admin-Token", "test-admin-token")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/markdown"))
                .andExpect(content().string(containsString("참여율: 밴딧 75.0% vs 무작위 75.0%, 차이 +0.0%p")));
    }

    /** 그룹 하나와 멤버 둘(2025-01-01 가입). [그룹, 멤버1, 멤버2] */
    private Long[] group() {
        Long first = user();
        Long second = user();
        String code = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        jdbc.update("INSERT INTO `groups` (name, owner_id, invite_code) VALUES ('정책', ?, ?)", first, code);
        Long group = jdbc.queryForObject("SELECT id FROM `groups` WHERE invite_code = ?", Long.class, code);
        jdbc.update("INSERT INTO group_members (group_id, user_id, role, joined_at) VALUES "
                + "(?, ?, 'owner', '2025-01-01 00:00:00'), (?, ?, 'member', '2025-01-01 00:00:00')", group, first, group, second);
        return new Long[] {group, first, second};
    }

    private Long user() {
        String email = "policy-" + UUID.randomUUID() + "@test.com";
        jdbc.update("INSERT INTO users (nickname, email, password_hash, terms_agreed_at, privacy_agreed_at) "
                + "VALUES ('정책참가자', ?, 'unused', NOW(), NOW())", email);
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }

    private Long mission(Long group, String date, String template, String policy, Double probability) {
        jdbc.update("INSERT INTO missions (group_id, content, category, mission_date, template, params, slot_no, "
                + "published_at, deadline_at, generation_source, template_policy, selection_prob) VALUES (?, '정책 미션', "
                + "'일상', ?, ?, '{}', 1, CONCAT(?, ' 09:00:00'), CONCAT(?, ' 23:00:00'), 'PLACEHOLDER', ?, ?)",
                group, date, template, date, date, policy, probability);
        return jdbc.queryForObject("SELECT id FROM missions WHERE group_id = ? AND mission_date = ?", Long.class, group, date);
    }

    private void submit(Long mission, Long... users) {
        for (Long user : users)
            jdbc.update("INSERT INTO submissions (mission_id, user_id, media_url, submitted_at) "
                    + "VALUES (?, ?, 'x.png', (SELECT published_at + INTERVAL 10 MINUTE FROM missions WHERE id = ?))",
                    mission, user, mission);
    }
}
