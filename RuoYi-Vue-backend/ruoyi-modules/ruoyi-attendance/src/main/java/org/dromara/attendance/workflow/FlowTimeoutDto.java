package org.dromara.attendance.workflow;


/**
 * 超时处理 DTO —— 宜搭审批节点“高级设置”里的超时处理。
 * duration + unit：超时时长（unit：WORKDAY 工作日 / NATURAL_DAY 自然日 / HOUR 小时 / MINUTE 分钟；
 * 本系统按自然时间计算，WORKDAY 按日历日换算，不扣节假日——见 README）。
 * action：REMIND 提醒 / AUTO_PASS 自动通过 / AUTO_REJECT 自动驳回 / AUTO_TRANSFER 自动转交管理员 / JUMP 跳转到指定节点。
 * remindCount：最多提醒次数（≤10）；remindIntervalMinutes：两次提醒间隔（分钟），仅 REMIND 时有效。
 * jumpNodeCode：action=JUMP 时的目标节点编码（设计器里选节点，前端传 nodeCode）。
 */
public class FlowTimeoutDto {
    private boolean enabled;
    private double duration;
    private String unit;
    private String action;
    private Integer remindCount;
    private Integer remindIntervalMinutes;
    private String jumpNodeCode;

    public boolean isEnabled() { return enabled; }
    public boolean getEnabled() { return enabled; }
    public FlowTimeoutDto setEnabled(boolean enabled) { this.enabled = enabled; return this; }
    public double getDuration() { return duration; }
    public FlowTimeoutDto setDuration(double duration) { this.duration = duration; return this; }
    public String getUnit() { return unit; }
    public FlowTimeoutDto setUnit(String unit) { this.unit = unit; return this; }
    public String getAction() { return action; }
    public FlowTimeoutDto setAction(String action) { this.action = action; return this; }
    public Integer getRemindCount() { return remindCount; }
    public FlowTimeoutDto setRemindCount(Integer remindCount) { this.remindCount = remindCount; return this; }
    public Integer getRemindIntervalMinutes() { return remindIntervalMinutes; }
    public FlowTimeoutDto setRemindIntervalMinutes(Integer remindIntervalMinutes) { this.remindIntervalMinutes = remindIntervalMinutes; return this; }
    public String getJumpNodeCode() { return jumpNodeCode; }
    public FlowTimeoutDto setJumpNodeCode(String jumpNodeCode) { this.jumpNodeCode = jumpNodeCode; return this; }
}
