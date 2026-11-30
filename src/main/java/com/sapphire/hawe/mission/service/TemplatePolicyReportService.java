package com.sapphire.hawe.mission.service;

import static com.sapphire.hawe.mission.service.ExperimentReportService.MIN_MISSIONS_PER_ARM;
import static com.sapphire.hawe.mission.service.ExperimentReportService.MIN_PAIRED_GROUPS;
import static com.sapphire.hawe.mission.service.ExperimentReportService.number;
import static com.sapphire.hawe.mission.service.ExperimentReportService.p;
import static com.sapphire.hawe.mission.service.ExperimentReportService.percent;
import static com.sapphire.hawe.mission.service.ExperimentReportService.percentRange;
import static com.sapphire.hawe.mission.service.ExperimentReportService.points;
import static com.sapphire.hawe.mission.service.ExperimentReportService.range;
import static com.sapphire.hawe.mission.service.ExperimentReportService.round;
import static com.sapphire.hawe.mission.service.ExperimentReportService.row;

import com.sapphire.hawe.global.time.SeoulTime;
import com.sapphire.hawe.mission.dao.ExperimentMapper;
import com.sapphire.hawe.mission.dao.ExperimentMissionRow;
import com.sapphire.hawe.mission.dao.TemplatePolicyMissionRow;
import com.sapphire.hawe.mission.dto.ExperimentReport.ArmSummary;
import com.sapphire.hawe.mission.dto.ExperimentReport.Comparison;
import com.sapphire.hawe.mission.dto.ExperimentReport.Paired;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.Ips;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.IpsEstimate;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.Period;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.Periods;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.TemplateShare;
import com.sapphire.hawe.mission.dto.TemplatePolicyReport.TemplateShares;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 틀 선택 정책(무작위 vs 밴딧) 비교 리포트(TODO_2/D5). 닫힌 미션 중 {@code template_policy} 가 RANDOM/BANDIT 인 것만 센다.
 * 지표·그룹 안 비교는 주제 실험 리포트(B9, {@link ExperimentReportService})를 그대로 쓰고, 선택 확률로 되돌린 가중 참여율(IPS)과
 * 틀 점유율을 더한다. 같은 입력에는 언제나 같은 결과다.
 */
@Service
public class TemplatePolicyReportService {

    /** 선택 확률이 1/20 보다 작아도 미션 하나가 20개 넘게 세지지 않게 */
    static final double WEIGHT_CAP = 20;

    private final ExperimentMapper experiments;

    public TemplatePolicyReportService(ExperimentMapper experiments) {
        this.experiments = experiments;
    }

    public TemplatePolicyReport report(LocalDate from, LocalDate to) {
        return build(experiments.findClosedPolicyMissions(from, to, SeoulTime.now()), from, to);
    }

    static TemplatePolicyReport build(List<TemplatePolicyMissionRow> rows, LocalDate from, LocalDate to) {
        List<TemplatePolicyMissionRow> random = policy(rows, TemplatePolicy.RANDOM);
        List<TemplatePolicyMissionRow> bandit = policy(rows, TemplatePolicy.BANDIT);
        int forced = policy(rows, TemplatePolicy.FORCED).size();
        int unrecorded = rows.size() - random.size() - bandit.size() - forced;
        List<ExperimentMissionRow> randomRows = List.copyOf(random);
        List<ExperimentMissionRow> banditRows = List.copyOf(bandit);
        Paired paired = ExperimentReportService.paired(banditRows, randomRows);
        Weighted randomIps = weighted(random);
        Weighted banditIps = weighted(bandit);
        Ips ips = new Ips(WEIGHT_CAP, randomIps.rounded(), banditIps.rounded(),
                randomIps.weighted() == null || banditIps.weighted() == null ? null
                        : round((banditIps.weighted() - randomIps.weighted()) * 100, 2),
                banditIps.weighted() == null ? null : round((banditIps.mean() - banditIps.weighted()) * 100, 2));
        Periods periods = new Periods(period(random), period(bandit));
        boolean underpowered = paired.groups() < MIN_PAIRED_GROUPS || random.size() < MIN_MISSIONS_PER_ARM
                || bandit.size() < MIN_MISSIONS_PER_ARM;

        List<String> warnings = new ArrayList<>();
        if (random.isEmpty() && bandit.isEmpty())
            warnings.add("기간 안에 틀 선택 정책이 기록된 닫힌 미션이 없다. 정책은 밴딧 연결(D4) 뒤에 발행된 미션부터 기록된다.");
        else if (bandit.isEmpty())
            warnings.add("밴딧 정책으로 나간 미션이 없어 비교를 생략했다. 밴딧이 켜져 있는지(HAWE_BANDIT_POLICY=bandit) 확인한다.");
        else if (random.isEmpty())
            warnings.add("무작위 정책으로 나간 미션이 없어 비교를 생략했다. 밴딧을 켜기 전 기간까지 넣어 본다.");
        if (underpowered)
            warnings.add("표본이 작아 결과를 믿기 어렵다 — 두 정책을 모두 겪은 그룹 " + paired.groups() + "개, 미션 무작위 "
                    + random.size() + "개·밴딧 " + bandit.size() + "개 (그룹 " + MIN_PAIRED_GROUPS + "개, 정책마다 미션 "
                    + MIN_MISSIONS_PER_ARM + "개 이상일 때 참고할 만하다). 경향 이상으로 말하지 않는다.");
        warnings.add("정책을 (그룹, 날짜)마다 무작위로 나눈 실험이 아니다. 설정 하나(hawe.bandit.template-policy)로 모든 그룹이 "
                + "한꺼번에 바뀌어 시기·그룹 차이가 섞인다. 단순 차이를 밴딧 효과라고 말하지 않고, 그룹 안 비교와 IPS 를 함께 본다.");
        if (periods.random().first() != null && periods.bandit().first() != null
                && (periods.bandit().first().isAfter(periods.random().last())
                || periods.random().first().isAfter(periods.bandit().last())))
            warnings.add("두 정책의 기간이 겹치지 않는다 (무작위 " + text(periods.random()) + ", 밴딧 " + text(periods.bandit())
                    + "). 그 사이의 시기 변화(방학·시험 기간·새로 들어온 그룹 등)와 정책 차이를 구분할 수 없다.");
        warnings.add("같은 그룹의 미션끼리는 서로 닮아서, 미션을 하나씩 센 z 검정의 p 는 실제보다 작게 나온다. "
                + "그룹 안에서 밴딧 날과 무작위 날을 비교한 값을 주 지표로 본다.");
        if (randomIps.clipped() + banditIps.clipped() > 0)
            warnings.add("선택 확률이 1/" + (int) WEIGHT_CAP + " 보다 작아 가중치를 " + (int) WEIGHT_CAP + "으로 자른 미션이 있다 — 무작위 "
                    + randomIps.clipped() + "개(" + percent(ips.random().clippedRatio()) + "), 밴딧 " + banditIps.clipped()
                    + "개(" + percent(ips.bandit().clippedRatio()) + "). 자른 만큼 드물게 뽑힌 틀이 덜 반영되어 IPS 보정이 약해진다.");
        if (randomIps.missing() + banditIps.missing() > 0)
            warnings.add("선택 확률이 없는 미션 " + (randomIps.missing() + banditIps.missing()) + "개는 IPS 에서만 뺐다.");
        if (unrecorded + forced > 0)
            warnings.add("정책이 기록되지 않은 미션 " + unrecorded + "개(D4 이전 발행)와 틀을 직접 지정한 미션 " + forced
                    + "개는 비교에서 뺐다.");
        if (paired.excludedGroups() > 0)
            warnings.add("한쪽 정책만 겪은 그룹 " + paired.excludedGroups() + "개는 그룹 안 비교에서 뺐다.");

        return new TemplatePolicyReport(from, to, underpowered, warnings,
                ExperimentReportService.summary(randomRows), ExperimentReportService.summary(banditRows),
                ExperimentReportService.compare(banditRows, randomRows), paired, ips,
                new TemplateShares(shares(random), shares(bandit)), periods, unrecorded, forced);
    }

    private static List<TemplatePolicyMissionRow> policy(List<TemplatePolicyMissionRow> rows, String policy) {
        return rows.stream().filter(row -> policy.equals(row.getTemplatePolicy())).toList();
    }

    /** 가중 평균의 반올림 전 값 (차이를 반올림 전 값으로 내려고). */
    private record Weighted(int missions, int missing, int clipped, Double mean, Double weighted) {
        IpsEstimate rounded() {
            return new IpsEstimate(missions, missing, clipped, missions == 0 ? null : round((double) clipped / missions, 4),
                    round(mean, 4), round(weighted, 4));
        }
    }

    /** Hajek: Σ(w × 참여율) / Σ w, w = min(1 / p, 상한). 선택 확률이 없거나 (0, 1] 밖이면 빼고 센다. */
    private static Weighted weighted(List<TemplatePolicyMissionRow> rows) {
        int missions = 0, missing = 0, clipped = 0;
        double weightSum = 0, weightedSum = 0, rateSum = 0;
        for (TemplatePolicyMissionRow row : rows) {
            Double probability = row.getSelectionProb();
            if (probability == null || !(probability > 0 && probability <= 1 + 1e-9)) { missing++; continue; }
            if (row.getEligible() <= 0) continue;   // 참여율이 없는 미션
            double rate = (double) row.getSubmitted() / row.getEligible();
            double weight = 1 / probability;
            if (weight > WEIGHT_CAP) { weight = WEIGHT_CAP; clipped++; }
            missions++;
            weightSum += weight;
            weightedSum += weight * rate;
            rateSum += rate;
        }
        if (missions == 0) return new Weighted(0, missing, 0, null, null);
        return new Weighted(missions, missing, clipped, rateSum / missions, weightedSum / weightSum);
    }

    /** 미션 수가 많은 틀부터 (같으면 이름순). */
    private static List<TemplateShare> shares(List<TemplatePolicyMissionRow> rows) {
        Map<String, long[]> byTemplate = new TreeMap<>();   // 틀 → [미션 수, 대상 인원 합, 제출 합]
        for (TemplatePolicyMissionRow row : rows) {
            long[] sums = byTemplate.computeIfAbsent(Objects.toString(row.getTemplate(), "?"), ignored -> new long[3]);
            sums[0]++;
            sums[1] += row.getEligible();
            sums[2] += row.getSubmitted();
        }
        return byTemplate.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<String, long[]> entry) -> -entry.getValue()[0])
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> new TemplateShare(entry.getKey(), (int) entry.getValue()[0],
                        round((double) entry.getValue()[0] / rows.size(), 4),
                        entry.getValue()[1] == 0 ? null : round((double) entry.getValue()[2] / entry.getValue()[1], 4)))
                .toList();
    }

    private static Period period(List<TemplatePolicyMissionRow> rows) {
        List<LocalDate> dates = rows.stream().map(ExperimentMissionRow::getMissionDate).filter(Objects::nonNull).sorted().toList();
        return dates.isEmpty() ? new Period(null, null) : new Period(dates.getFirst(), dates.getLast());
    }

    private static String text(Period period) {
        return period == null || period.first() == null ? "-" : period.first() + " ~ " + period.last();
    }

    /** 발표·문서에 바로 붙일 수 있는 Markdown. */
    public static String markdown(TemplatePolicyReport report) {
        ArmSummary random = report.random();
        ArmSummary bandit = report.bandit();
        Comparison difference = report.difference();
        Paired paired = report.paired();
        Ips ips = report.ips();
        StringBuilder md = new StringBuilder();
        md.append("# 틀 선택 정책 비교 — 무작위 vs 밴딧\n\n");
        md.append("기간: ").append(report.from()).append(" ~ ").append(report.to()).append(" (닫힌 미션 중 정책이 기록된 것만)\n\n");
        if (report.underpowered()) md.append("> **주의: 표본이 작아 결과를 믿기 어렵다.** 아래 \"주의\"를 먼저 읽는다.\n\n");
        md.append("> 정책을 무작위로 나눈 실험이 아니다. 차이를 밴딧 효과라고 단정하지 않는다.\n\n");
        md.append("## 요약\n\n");
        md.append("- 참여율: 밴딧 ").append(percent(bandit.participation())).append(" vs 무작위 ")
                .append(percent(random.participation())).append(", 차이 ").append(points(difference.differencePoints()))
                .append(" (z 검정 p ").append(p(difference.pValue())).append(")\n");
        md.append("- 그룹 안 비교(주 지표): 그룹 ").append(paired.groups()).append("개, 평균 차이 ")
                .append(points(paired.meanDifferencePoints())).append(" (95% CI ").append(range(paired.ci95()))
                .append(paired.bootstrapCi95() == null ? "" : ", 부트스트랩 " + range(paired.bootstrapCi95()))
                .append(", 부호 검정 p ").append(p(paired.signTestP())).append(") — 밴딧 날이 높은 그룹 ")
                .append(paired.positive()).append(", 낮은 그룹 ").append(paired.negative()).append(", 같은 그룹 ")
                .append(paired.ties()).append('\n');
        md.append("- 틀을 고른 효과(IPS): 밴딧 미션 평균 참여율 ").append(percent(ips.bandit().missionMeanParticipation()))
                .append(" vs 같은 날 틀을 고르게 뽑았다면 ").append(percent(ips.bandit().weightedParticipation()))
                .append(", 차이 ").append(points(ips.banditChoiceGainPoints()))
                .append(" (가중치 상한 ").append((int) ips.weightCap()).append(")\n\n");

        md.append("## 정책별 지표\n\n| 지표 | 무작위 | 밴딧 |\n|---|---|---|\n");
        row(md, "미션 수", random.missions(), bandit.missions());
        row(md, "그룹 수", random.groups(), bandit.groups());
        row(md, "(그룹, 날짜) 수", random.groupDays(), bandit.groupDays());
        row(md, "기간", text(report.periods().random()), text(report.periods().bandit()));
        row(md, "대상 인원 합 / 제출 합", random.eligible() + " / " + random.submitted(),
                bandit.eligible() + " / " + bandit.submitted());
        row(md, "참여율 (95% CI)", percent(random.participation()) + " (" + percentRange(random.participationCi95()) + ")",
                percent(bandit.participation()) + " (" + percentRange(bandit.participationCi95()) + ")");
        row(md, "(그룹, 날짜) 평균 참여율", percent(random.groupDayMeanParticipation()),
                percent(bandit.groupDayMeanParticipation()));
        row(md, "마감 전 제출 비율", percent(random.onTimeRate()), percent(bandit.onTimeRate()));
        row(md, "미션당 반응+댓글", number(random.engagementPerMission()), number(bandit.engagementPerMission()));
        row(md, "첫 제출까지 중앙값(분)", number(random.medianFirstSubmitMinutes()), number(bandit.medianFirstSubmitMinutes()));
        row(md, "IPS 가중 참여율", percent(ips.random().weightedParticipation()), percent(ips.bandit().weightedParticipation()));
        row(md, "가중치를 자른 미션", clipped(ips.random()), clipped(ips.bandit()));

        md.append("\n## 틀 점유율\n\n| 틀 | 무작위 미션 (점유율) | 무작위 참여율 | 밴딧 미션 (점유율) | 밴딧 참여율 |\n|---|---|---|---|---|\n");
        Map<String, TemplateShare> randomShares = byTemplate(report.templateShare().random());
        Map<String, TemplateShare> banditShares = byTemplate(report.templateShare().bandit());
        Set<String> templates = new LinkedHashSet<>();
        report.templateShare().bandit().forEach(share -> templates.add(share.template()));
        report.templateShare().random().forEach(share -> templates.add(share.template()));
        for (String template : templates.stream().sorted(Comparator.comparingInt((String t) ->
                -(missions(randomShares.get(t)) + missions(banditShares.get(t)))).thenComparing(Function.identity())).toList()) {
            md.append("| ").append(template).append(" | ").append(shareText(randomShares.get(template))).append(" | ")
                    .append(randomShares.containsKey(template) ? percent(randomShares.get(template).participation()) : "-")
                    .append(" | ").append(shareText(banditShares.get(template))).append(" | ")
                    .append(banditShares.containsKey(template) ? percent(banditShares.get(template).participation()) : "-")
                    .append(" |\n");
        }
        md.append("\n## 주의\n\n");
        for (String warning : report.warnings()) md.append("- ").append(warning).append('\n');
        return md.toString();
    }

    private static Map<String, TemplateShare> byTemplate(List<TemplateShare> shares) {
        return shares.stream().collect(Collectors.toMap(TemplateShare::template, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private static int missions(TemplateShare share) {
        return share == null ? 0 : share.missions();
    }

    private static String shareText(TemplateShare share) {
        return share == null ? "0" : share.missions() + " (" + percent(share.share()) + ")";
    }

    private static String clipped(IpsEstimate estimate) {
        return estimate.missions() == 0 ? "-" : estimate.clippedMissions() + "개 (" + percent(estimate.clippedRatio()) + ")";
    }
}
