package com.sapphire.hawe.mission.dto;

import com.sapphire.hawe.mission.dto.ExperimentReport.ArmSummary;
import com.sapphire.hawe.mission.dto.ExperimentReport.Comparison;
import com.sapphire.hawe.mission.dto.ExperimentReport.Paired;

import java.time.LocalDate;
import java.util.List;

/**
 * 틀 선택 정책(무작위 vs 밴딧) 비교 리포트(TODO_2/D5). 지표 묶음·차이·그룹 안 비교는 주제 실험 리포트(B9)와 같은 모양이고,
 * 차이는 모두 <b>밴딧 − 무작위</b>(%p)다. 비율은 0~1. 사람·그룹을 알아볼 값은 없다.
 *
 * @param random             {@code template_policy = RANDOM} 으로 나간 닫힌 미션
 * @param bandit             {@code template_policy = BANDIT} 으로 나간 닫힌 미션
 * @param paired             그룹 안에서 밴딧 날과 무작위 날을 비교 (주 지표, {@code meanDifferencePoints} = 밴딧 − 무작위)
 * @param ips                선택 확률로 되돌린 가중 참여율
 * @param templateShare      정책별 틀 점유율
 * @param periods            정책별로 미션이 있던 첫날·마지막 날 (시기 교란 확인용)
 * @param unrecordedMissions 정책이 기록되지 않아 뺀 미션 수 (D4 이전에 발행)
 * @param forcedMissions     틀을 직접 지정해서 뺀 미션 수 ({@code FORCED})
 */
public record TemplatePolicyReport(LocalDate from, LocalDate to, boolean underpowered, List<String> warnings,
        ArmSummary random, ArmSummary bandit, Comparison difference, Paired paired, Ips ips,
        TemplateShares templateShare, Periods periods, int unrecordedMissions, int forcedMissions) {

    /**
     * 역확률 가중(Hajek) 추정. 미션마다 가중치 {@code w = min(1 / selection_prob, weightCap)} 로
     * {@code Σ(w × 참여율) / Σ w}. 자주 뽑힌 틀은 덜, 드물게 뽑힌 틀은 더 세서 "그날 틀을 고르게 뽑았다면"의 참여율에 가깝게 만든다.
     *
     * @param differencePoints       가중 참여율 차이 (밴딧 − 무작위, %p). 틀 고르는 효과를 걷어낸 뒤 남는 차이라 시기·그룹 차이에 가깝다
     * @param banditChoiceGainPoints 밴딧 미션의 (단순 평균 참여율 − 가중 참여율), %p. 같은 (그룹, 날짜)에서 틀을 고르게 뽑았을 때보다
     *                               밴딧이 고른 틀이 얼마나 나았는지의 추정
     */
    public record Ips(double weightCap, IpsEstimate random, IpsEstimate bandit, Double differencePoints,
            Double banditChoiceGainPoints) {
    }

    /**
     * @param missions                 가중 평균에 넣은 미션 수 (선택 확률이 있고 대상 인원이 1명 이상)
     * @param missingProbability       선택 확률이 없거나 0 이하라 뺀 미션 수
     * @param clippedMissions          가중치가 상한에 걸린 미션 수 (선택 확률 &lt; 1 / weightCap)
     * @param clippedRatio             clippedMissions ÷ missions
     * @param missionMeanParticipation 같은 미션들의 단순 평균 참여율 (미션마다 제출 ÷ 대상 인원)
     * @param weightedParticipation    가중 참여율
     */
    public record IpsEstimate(int missions, int missingProbability, int clippedMissions, Double clippedRatio,
            Double missionMeanParticipation, Double weightedParticipation) {
    }

    public record TemplateShares(List<TemplateShare> random, List<TemplateShare> bandit) {
    }

    /**
     * @param share         그 정책 미션 중 이 틀의 비율
     * @param participation 그 정책에서 이 틀 미션의 참여율 (제출 합 ÷ 대상 인원 합)
     */
    public record TemplateShare(String template, int missions, Double share, Double participation) {
    }

    public record Periods(Period random, Period bandit) {
    }

    /** 미션이 없으면 둘 다 null. */
    public record Period(LocalDate first, LocalDate last) {
    }
}
