package org.dromara.attendance.model;

import java.util.List;

/** 整月排班保存结果（含逐格变更明细，供审计与前端提示）。 */
public record SaveMonthGridResult(
        Long groupId,
        int year,
        int month,
        int employees,
        int schedules,
        int changeCount,
        List<Change> changes
) {

    /** 一处格子变更（旧班次 -> 新班次，null 表示休息）。 */
    public record Change(Long employeeId, String employeeName, String deptName, String date,
                         String oldShiftName, String newShiftName) {
    }
}
