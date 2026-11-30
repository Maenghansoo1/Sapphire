package com.sapphire.hawe.mission.service;

import com.sapphire.hawe.mission.dao.TemplatePolicyMissionRow;
import com.sapphire.hawe.mission.dto.ExperimentReport.ArmSummary;
import com.sapphire.hawe.mission.dto.ExperimentReport.Paired;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.IpsEstimate;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.Period;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.TemplateShare;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 틀 선택 정책 리포트(TODO_2/D5) — 손으로 계산한 값과 맞는지. */
class TemplatePolicyReportServiceTests {

    private static final LocalDate DAY1 = LocalDate.of(2026, 11, 2);
    private static final LocalDate DAY2 = LocalDate.of(2026, 11, 3);

    /*
     * 그룹 1: 1일 무작위 PHOTO_NOW(2/4, p 0.25), 2일 밴딧 TEXT_ACROSTIC(4/4, p 0.5)
     * 그룹 2: 1일 무작위 DRAW_A_TO_B(1/2, p 0.25), 2일 밴딧 TEXT_ACROSTIC(1/2, p 0.04 → 가중치 25 를 20 으로 자름)
     * 그룹 3: 1일 밴딧 PHOTO_NOW(3/3, 선택 확률 없음) — 밴딧만 겪어 그룹 안 비교에서 빠지고 IPS 에서도 빠짐
     * 그룹 4: 정책 없음(D4 이전) 1개, 직접 지정 1개 — 개수만 센다
     */
    private static final List<TemplatePolicyMissionRow> ROWS = List.of(
            row(1, DAY1, "RANDOM", "PHOTO_NOW", 0.25, 4, 2, 2, 3, 600L),
            row(2, DAY1, "RANDOM", "DRAW_A_TO_B", 0.25, 2, 1, 0, 1, 1200L),
            row(1, DAY2, "BANDIT", "TEXT_ACROSTIC", 0.5, 4, 4, 3, 6, 120L),
            row(2, DAY2, "BANDIT", "TEXT_ACROSTIC", 0.04, 2, 1, 1, 0, 300L),
            row(3, DAY1, "BANDIT", "PHOTO_NOW", null, 3, 3, 3, 3, 60L),
            row(4, DAY1, null, "PHOTO_NOW", null, 5, 5, 5, 0, 10L),
            row(4, DAY2, "FORCED", "TEXT_REVIEW", null, 5, 0, 0, 0, null));

    @Test
    void policySummariesFollowTheDefinitions() {
        TemplatePolicyReport report = TemplatePolicyReportService.build(ROWS, DAY1, DAY2);
        ArmSummary random = report.random();
        assertEquals(2, random.missions());
        assertEquals(2, random.groups());
        assertEquals(6, random.eligible());
        assertEquals(3, random.submitted());
        assertEquals(0.5, random.participation());               // 3 / 6
        assertEquals(0.6667, random.onTimeRate());               // 2 / 3
        assertEquals(2.0, random.engagementPerMission());        // 4 / 2
        assertEquals(15.0, random.medianFirstSubmitMinutes());   // 10, 20분
        ArmSummary bandit = report.bandit();
        assertEquals(3, bandit.missions());
        assertEquals(3, bandit.groups());
        assertEquals(9, bandit.eligible());
        assertEquals(8, bandit.submitted());
        assertEquals(0.8889, bandit.participation());            // 8 / 9
        assertEquals(0.8333, bandit.groupDayMeanParticipation()); // (1 + 0.5 + 1) / 3
        assertEquals(0.875, bandit.onTimeRate());                // 7 / 8
        assertEquals(3.0, bandit.engagementPerMission());        // 9 / 3
        assertEquals(2.0, bandit.medianFirstSubmitMinutes());    // 1, 2, 5분
        assertEquals(1, report.unrecordedMissions());
        assertEquals(1, report.forcedMissions());
        assertEquals(new Period(DAY1, DAY1), report.periods().random());
        assertEquals(new Period(DAY1, DAY2), report.periods().bandit());
    }

    @Test
    void differenceAndPairedAreBanditMinusRandom() {
        TemplatePolicyReport report = TemplatePolicyReportService.build(ROWS, DAY1, DAY2);
        assertEquals(38.89, report.difference().differencePoints());   // (8/9 − 3/6) × 100
        Paired paired = report.paired();
        assertEquals(2, paired.groups());            // 그룹 1: 100 − 50 = +50, 그룹 2: 50 − 50 = 0
        assertEquals(1, paired.excludedGroups());    // 그룹 3
        assertEquals(25.0, paired.meanDifferencePoints());
        assertEquals(1, paired.positive());
        assertEquals(0, paired.negative());
        assertEquals(1, paired.ties());
        assertEquals(1.0, paired.signTestP());
        assertTrue(report.underpowered());
        assertEquals(report, TemplatePolicyReportService.build(ROWS, DAY1, DAY2));   // 같은 입력 → 같은 결과
    }

    @Test
    void ipsWeightsByInverseSelectionProbabilityWithACap() {
        TemplatePolicyReport report = TemplatePolicyReportService.build(ROWS, DAY1, DAY2);
        assertEquals(20.0, report.ips().weightCap());
        // 무작위: 확률이 같아 가중치도 같다 → 단순 평균과 같다
        assertEquals(new IpsEstimate(2, 0, 0, 0.0, 0.5, 0.5), report.ips().random());
        // 밴딧: 그룹 1 (참여율 1, 가중치 2), 그룹 2 (0.5, 25 → 20), 그룹 3 확률 없음 → (2 × 1 + 20 × 0.5) / 22 = 0.5455
        assertEquals(new IpsEstimate(2, 1, 1, 0.5, 0.75, 0.5455), report.ips().bandit());
        assertEquals(4.55, report.ips().differencePoints());          // (12/22 − 0.5) × 100
        assertEquals(20.45, report.ips().banditChoiceGainPoints());   // (0.75 − 12/22) × 100
    }

    @Test
    void hajekSmallHandExample() {
        // 가중치 2, 4, 20(1/0.01 = 100 을 자름) → (2 × 1 + 4 × 0.5 + 20 × 0) / 26 = 0.1538. 자르지 않았다면 4/106 = 0.0377
        // 확률 0 과 1.5 는 잘못된 값이라 IPS 에서만 뺀다
        List<TemplatePolicyMissionRow> rows = List.of(
                row(1, DAY1, "BANDIT", "PHOTO_NOW", 0.5, 2, 2, 2, 0, 60L),
                row(2, DAY1, "BANDIT", "TEXT_ACROSTIC", 0.25, 2, 1, 1, 0, 60L),
                row(3, DAY1, "BANDIT", "DRAW_A_TO_B", 0.01, 2, 0, 0, 0, null),
                row(4, DAY1, "BANDIT", "PHOTO_NOW", 0.0, 2, 2, 2, 0, 60L),
                row(5, DAY1, "BANDIT", "PHOTO_NOW", 1.5, 2, 2, 2, 0, 60L));
        TemplatePolicyReport report = TemplatePolicyReportService.build(rows, DAY1, DAY1);
        IpsEstimate bandit = report.ips().bandit();
        assertEquals(new IpsEstimate(3, 2, 1, 0.3333, 0.5, 0.1538), bandit);
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("무작위 0개(-), 밴딧 1개(33.3%)")), report.warnings().toString());
        assertTrue(report.warnings().contains("선택 확률이 없는 미션 2개는 IPS 에서만 뺐다."));
    }

    @Test
    void templateSharesPerPolicy() {
        TemplatePolicyReport report = TemplatePolicyReportService.build(ROWS, DAY1, DAY2);
        assertEquals(List.of(new TemplateShare("DRAW_A_TO_B", 1, 0.5, 0.5), new TemplateShare("PHOTO_NOW", 1, 0.5, 0.5)),
                report.templateShare().random());
        assertEquals(List.of(new TemplateShare("TEXT_ACROSTIC", 2, 0.6667, 0.8333), new TemplateShare("PHOTO_NOW", 1, 0.3333, 1.0)),
                report.templateShare().bandit());
    }

    @Test
    void warningsExplainExclusionsAndConfounding() {
        List<String> warnings = TemplatePolicyReportService.build(ROWS, DAY1, DAY2).warnings();
        assertTrue(warnings.getFirst().startsWith("표본이 작아 결과를 믿기 어렵다 — 두 정책을 모두 겪은 그룹 2개, 미션 무작위 2개·밴딧 3개"));
        assertTrue(warnings.stream().anyMatch(w -> w.startsWith("정책을 (그룹, 날짜)마다 무작위로 나눈 실험이 아니다")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("무작위 0개(0.0%), 밴딧 1개(50.0%)")));
        assertTrue(warnings.contains("선택 확률이 없는 미션 1개는 IPS 에서만 뺐다."));
        assertTrue(warnings.contains("정책이 기록되지 않은 미션 1개(D4 이전 발행)와 틀을 직접 지정한 미션 1개는 비교에서 뺐다."));
        assertTrue(warnings.contains("한쪽 정책만 겪은 그룹 1개는 그룹 안 비교에서 뺐다."));
        assertTrue(warnings.stream().noneMatch(w -> w.startsWith("두 정책의 기간이 겹치지 않는다")));   // 1일이 겹친다
    }

    @Test
    void separatePeriodsAreFlagged() {
        List<TemplatePolicyMissionRow> rows = List.of(
                row(1, DAY1, "RANDOM", "PHOTO_NOW", 0.25, 2, 1, 1, 0, 60L),
                row(1, DAY2, "BANDIT", "PHOTO_NOW", 0.5, 2, 2, 2, 0, 60L));
        assertTrue(TemplatePolicyReportService.build(rows, DAY1, DAY2).warnings()
                .contains("두 정책의 기간이 겹치지 않는다 (무작위 2026-11-02 ~ 2026-11-02, 밴딧 2026-11-03 ~ 2026-11-03). "
                        + "그 사이의 시기 변화(방학·시험 기간·새로 들어온 그룹 등)와 정책 차이를 구분할 수 없다."));
    }

    @Test
    void onePolicyOnlySkipsTheComparison() {
        List<TemplatePolicyMissionRow> rows = List.of(row(1, DAY1, "RANDOM", "PHOTO_NOW", 0.25, 2, 1, 1, 0, 60L));
        TemplatePolicyReport report = TemplatePolicyReportService.build(rows, DAY1, DAY1);
        assertEquals(0.5, report.random().participation());
        assertNull(report.bandit().participation());
        assertNull(report.difference().differencePoints());
        assertEquals(0, report.paired().groups());
        assertNull(report.paired().meanDifferencePoints());
        assertNull(report.ips().differencePoints());
        assertNull(report.ips().banditChoiceGainPoints());
        assertEquals(new Period(null, null), report.periods().bandit());
        assertTrue(report.warnings().getFirst().startsWith("밴딧 정책으로 나간 미션이 없어 비교를 생략했다"));
        assertTrue(TemplatePolicyReportService.markdown(report).contains("참여율: 밴딧 - vs 무작위 50.0%, 차이 -"));
    }

    @Test
    void emptyPeriodSaysWhy() {
        TemplatePolicyReport report = TemplatePolicyReportService.build(List.of(), DAY1, DAY2);
        assertNull(report.random().participation());
        assertTrue(report.underpowered());
        assertTrue(report.warnings().getFirst().startsWith("기간 안에 틀 선택 정책이 기록된 닫힌 미션이 없다"));
        assertTrue(report.templateShare().bandit().isEmpty());
        assertTrue(TemplatePolicyReportService.markdown(report).contains("| 가중치를 자른 미션 | - | - |"));
    }

    @Test
    void reportsCarryNoIdentifiers() {
        String json = new ObjectMapper().writeValueAsString(TemplatePolicyReportService.build(ROWS, DAY1, DAY2));
        for (String key : List.of("groupId", "missionId", "userId", "nickname", "content"))
            assertFalse(json.contains(key), key);
    }

    @Test
    void markdownIsReadyToPaste() {
        String markdown = TemplatePolicyReportService.markdown(TemplatePolicyReportService.build(ROWS, DAY1, DAY2));
        assertTrue(markdown.startsWith("# 틀 선택 정책 비교 — 무작위 vs 밴딧\n"));
        assertTrue(markdown.contains("기간: 2026-11-02 ~ 2026-11-03"));
        assertTrue(markdown.contains("**주의: 표본이 작아 결과를 믿기 어렵다.**"));
        assertTrue(markdown.contains("> 정책을 무작위로 나눈 실험이 아니다."));
        assertTrue(markdown.contains("참여율: 밴딧 88.9% vs 무작위 50.0%, 차이 +38.9%p"));
        assertTrue(markdown.contains("그룹 2개, 평균 차이 +25.0%p"));
        assertTrue(markdown.contains("밴딧 날이 높은 그룹 1, 낮은 그룹 0, 같은 그룹 1"));
        assertTrue(markdown.contains("밴딧 미션 평균 참여율 75.0% vs 같은 날 틀을 고르게 뽑았다면 "));
        assertTrue(markdown.contains("| 기간 | 2026-11-02 ~ 2026-11-02 | 2026-11-02 ~ 2026-11-03 |"));
        assertTrue(markdown.contains("| 가중치를 자른 미션 | 0개 (0.0%) | 1개 (50.0%) |"));
        // 틀 점유율: 두 정책 합이 많은 틀부터, 같으면 이름순
        int photo = markdown.indexOf("| PHOTO_NOW | 1 (50.0%) | 50.0% | 1 (33.3%) | 100.0% |");
        int acrostic = markdown.indexOf("| TEXT_ACROSTIC | 0 | - | 2 (66.7%) | 83.3% |");
        int draw = markdown.indexOf("| DRAW_A_TO_B | 1 (50.0%) | 50.0% | 0 | - |");
        assertTrue(photo > 0 && photo < acrostic && acrostic < draw, markdown);
    }

    private static TemplatePolicyMissionRow row(long group, LocalDate date, String policy, String template,
            Double probability, long eligible, long submitted, long onTime, long engagement, Long firstSubmitSeconds) {
        TemplatePolicyMissionRow row = new TemplatePolicyMissionRow();
        row.setGroupId(group);
        row.setMissionDate(date);
        row.setTemplatePolicy(policy);
        row.setTemplate(template);
        row.setSelectionProb(probability);
        row.setEligible(eligible);
        row.setSubmitted(submitted);
        row.setOnTime(onTime);
        row.setEngagement(engagement);
        row.setFirstSubmitSeconds(firstSubmitSeconds);
        return row;
    }
}
