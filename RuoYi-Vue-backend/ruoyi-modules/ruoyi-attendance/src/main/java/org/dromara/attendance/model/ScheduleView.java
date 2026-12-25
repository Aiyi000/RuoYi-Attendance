package org.dromara.attendance.model;

import java.time.LocalDate;
import java.time.LocalTime;

/** 排班视图（一员工一天一行，班次名/起止/工时为保存时快照）。 */
public record ScheduleView(
        Long id,
        Long employeeId,
        LocalDate workDate,
        Long shiftId,
        String shiftName,
        LocalTime startTime,
        LocalTime endTime,
        Double scheduledHours
) {
}
