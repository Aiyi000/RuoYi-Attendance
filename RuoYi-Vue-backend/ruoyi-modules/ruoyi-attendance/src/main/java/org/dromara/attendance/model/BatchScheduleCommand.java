package org.dromara.attendance.model;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 批量排班命令：优先按 shiftId 排班；无 shiftId 时按 shiftName 找班次，
 * 找不到则用 startTime/endTime 手工排班（原系统兼容口径）。
 * skipRestDay=true 时跳过休息日（放假日与周末跳过、调休上班日不跳，按节假日历判定）。
 */
public record BatchScheduleCommand(
        @NotEmpty List<Long> employeeIds,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        Long shiftId,
        String shiftName,
        LocalTime startTime,
        LocalTime endTime,
        Boolean skipRestDay
) {
}
