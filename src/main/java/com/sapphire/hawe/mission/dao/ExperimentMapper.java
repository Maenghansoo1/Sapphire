package com.sapphire.hawe.mission.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ExperimentMapper {

    /** 닫힌 미션 하나의 참여 숫자 (대상 인원·제출·마감 전 제출·반응+댓글·첫 제출까지 초). 별이(AI) 반응·댓글은 빼고 센다. */
    String MISSION_NUMBERS = MissionMapper.MEMBER_COUNT + "AS eligible, "
            + "(SELECT COUNT(*) FROM submissions s WHERE s.mission_id = m.id) AS submitted, "
            + "(SELECT COUNT(*) FROM submissions s WHERE s.mission_id = m.id AND s.is_late = 0) AS on_time, "
            + "(SELECT COUNT(*) FROM reactions r JOIN submissions s ON s.id = r.submission_id WHERE s.mission_id = m.id "
            + "AND NOT EXISTS (SELECT 1 FROM users au WHERE au.id = r.user_id AND au.is_ai = 1)) "
            + "+ (SELECT COUNT(*) FROM comments c JOIN submissions s ON s.id = c.submission_id "
            + "WHERE s.mission_id = m.id AND NOT EXISTS (SELECT 1 FROM users au WHERE au.id = c.user_id "
            + "AND au.is_ai = 1)) AS engagement, "
            + "(SELECT TIMESTAMPDIFF(SECOND, m.published_at, MIN(s.submitted_at)) FROM submissions s "
            + "WHERE s.mission_id = m.id) AS first_submit_seconds ";

    /** 기간 안이고 닫힌 미션(마감이 지났고 현재 미션이 아님). */
    String CLOSED_IN_PERIOD = "m.mission_date BETWEEN #{from} AND #{to} "
            + "AND m.deadline_at < #{now} AND NOT (" + MissionMapper.CURRENT + ") ";

    /**
     * 기간 안의 실험 미션 중 닫힌 것(마감이 지났고 현재 미션이 아님)의 참여 숫자. 대상 인원은 달력과 같은 기준
     * ({@link MissionMapper#MEMBER_COUNT}) — 미션이 열린 뒤 들어온 사람은 빼고 냈다가 나간 사람은 넣는다.
     */
    @Select("SELECT m.id AS mission_id, m.group_id, m.mission_date, m.experiment_arm, m.generation_source, "
            + MISSION_NUMBERS
            + "FROM missions m WHERE m.experiment_arm IS NOT NULL AND " + CLOSED_IN_PERIOD
            + "ORDER BY m.mission_date, m.group_id, m.slot_no")
    List<ExperimentMissionRow> findClosedExperimentMissions(@Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("now") LocalDateTime now);

    /**
     * 틀 선택 정책 리포트(TODO_2/D5)용: 기간 안의 닫힌 미션 전부와 틀·정책·선택 확률. 주제 실험(B9) 여부와 상관없다.
     * 정책이 없는(D4 이전) 미션·직접 지정(FORCED) 미션도 개수를 세려고 함께 읽는다.
     */
    @Select("SELECT m.id AS mission_id, m.group_id, m.mission_date, m.experiment_arm, m.generation_source, "
            + "m.template, m.template_policy, m.selection_prob, " + MISSION_NUMBERS
            + "FROM missions m WHERE " + CLOSED_IN_PERIOD
            + "ORDER BY m.mission_date, m.group_id, m.slot_no")
    List<TemplatePolicyMissionRow> findClosedPolicyMissions(@Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("now") LocalDateTime now);
}
