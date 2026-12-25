package org.dromara.attendance.model;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 打卡手动录入命令（钉钉同步阶段 2d 前的数据入口）：
 * punches 为当天全部打卡时刻（多段班 2×段数次，跨夜下班卡填次日凌晨时刻），
 * 按传入顺序保存（首末即 checkIn/checkOut）；同员工同日重复录入为覆盖更新。
 */
public record PunchCommand(
        @NotNull Long employeeId,
        @NotNull LocalDate workDate,
        List<LocalTime> punches,
        String source
) {
}
