package org.dromara.attendance.model;

import java.util.List;
import java.util.Map;

/**
 * 月度排班表（一个考勤组 × 一个月；groupId 为空表示全部员工）。
 * cells 为 employeeId -> 日期(yyyy-MM-dd) -> shiftId，缺 key 表示休息/未排。
 */
public record MonthGridView(
        Long groupId,
        int year,
        int month,
        List<String> days,
        List<EmployeeRow> employees,
        List<ShiftView> shifts,
        Map<String, Map<String, Long>> cells
) {

    /** 排班表员工行（按部门、部门内行顺序、姓名排序）。 */
    public record EmployeeRow(Long id, String name, Long deptId, String deptName, Long groupId) {
    }
}
