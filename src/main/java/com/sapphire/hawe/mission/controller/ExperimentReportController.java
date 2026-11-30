package com.sapphire.hawe.mission.controller;

import com.sapphire.hawe.global.exception.BusinessException;
import com.sapphire.hawe.global.exception.CommonErrorCode;
import com.sapphire.hawe.mission.service.ExperimentReportService;
import com.sapphire.hawe.mission.service.TemplatePolicyReportService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * 내부 실험 리포트 — 주제 비교(B9)와 틀 선택 정책 비교(TODO_2/D5). 사용자 JWT 와 따로 {@code X-Admin-Token} 헤더가 설정
 * {@code hawe.admin.token} 과 같아야 한다. 토큰을 설정하지 않았거나 다르면 엔드포인트가 없는 것처럼 404.
 */
@RestController
public class ExperimentReportController {

    static final int MAX_DAYS = 366;
    private static final MediaType MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);

    private final ExperimentReportService reports;
    private final TemplatePolicyReportService policyReports;
    private final byte[] adminToken;

    public ExperimentReportController(ExperimentReportService reports, TemplatePolicyReportService policyReports,
            @Value("${hawe.admin.token:}") String adminToken) {
        this.reports = reports;
        this.policyReports = policyReports;
        this.adminToken = adminToken.strip().getBytes(StandardCharsets.UTF_8);
    }

    // 날짜는 글로 받아 토큰을 먼저 확인한다 (형식 오류 응답으로 엔드포인트가 드러나지 않게)
    @GetMapping("/internal/experiments/topic")
    public ResponseEntity<?> topic(@RequestHeader(value = "X-Admin-Token", required = false) String token,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "json") String format) {
        LocalDate[] period = checked(token, from, to, format);
        var report = reports.report(period[0], period[1]);
        if (format.equals("md")) return ResponseEntity.ok().contentType(MARKDOWN).body(ExperimentReportService.markdown(report));
        return ResponseEntity.ok(report);
    }

    /** 틀 선택 정책(무작위 vs 밴딧) 비교. 규칙(토큰·기간·형식)은 위와 같다. */
    @GetMapping("/internal/experiments/template-policy")
    public ResponseEntity<?> templatePolicy(@RequestHeader(value = "X-Admin-Token", required = false) String token,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "json") String format) {
        LocalDate[] period = checked(token, from, to, format);
        var report = policyReports.report(period[0], period[1]);
        if (format.equals("md")) return ResponseEntity.ok().contentType(MARKDOWN).body(TemplatePolicyReportService.markdown(report));
        return ResponseEntity.ok(report);
    }

    /** 토큰이 틀리면 404, 그다음 기간(366일 미만, 시작 ≤ 끝)·형식(json|md)이 틀리면 400. [시작, 끝] */
    private LocalDate[] checked(String token, String from, String to, String format) {
        if (adminToken.length == 0 || token == null
                || !MessageDigest.isEqual(adminToken, token.strip().getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        LocalDate start = date(from);
        LocalDate end = date(to);
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS || !format.matches("json|md"))
            throw new BusinessException(CommonErrorCode.VALIDATION_ERROR);
        return new LocalDate[] {start, end};
    }

    private static LocalDate date(String value) {
        try {
            if (value == null) throw new BusinessException(CommonErrorCode.VALIDATION_ERROR);
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            throw new BusinessException(CommonErrorCode.VALIDATION_ERROR);
        }
    }
}
