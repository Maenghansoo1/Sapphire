package com.sapphire.hawe.mission.dao;

/** 틀 선택 정책 리포트(TODO_2/D5)용 닫힌 미션 하나: 실험 리포트 숫자 + 틀·정책·선택 확률 (사람을 알아볼 정보 없음). */
public class TemplatePolicyMissionRow extends ExperimentMissionRow {
    private String template;
    private String templatePolicy;
    private Double selectionProb;

    public String getTemplate() { return template; }
    public void setTemplate(String template) { this.template = template; }
    public String getTemplatePolicy() { return templatePolicy; }
    public void setTemplatePolicy(String templatePolicy) { this.templatePolicy = templatePolicy; }
    public Double getSelectionProb() { return selectionProb; }
    public void setSelectionProb(Double selectionProb) { this.selectionProb = selectionProb; }
}
