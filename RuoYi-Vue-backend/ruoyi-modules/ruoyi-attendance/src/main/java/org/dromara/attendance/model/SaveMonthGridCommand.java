package org.dromara.attendance.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/**
 * 整月排班保存命令：cells 是目标员工该月的完整状态（shiftId 为空=休息不建排班），
 * 保存为原子操作（先全量校验，再清空重写）。
 */
public record SaveMonthGridCommand(
        Long groupId,
        @Min(2000) @Max(2100) int year,
        @Min(1) @Max(12) int month,
        List<Cell> cells
) {

    /** 一格排班。 */
    public record Cell(@NotNull Long employeeId, @NotNull LocalDate date, Long shiftId) {
    }
}
