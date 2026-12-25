package org.dromara.attendance.model;

/**
 * 考勤组下拉选项（排班/月报用；groupId 为 null 表示「未分组」）。
 */
public record GroupOptionView(Long groupId, String name, Long employeeCount) {
}
