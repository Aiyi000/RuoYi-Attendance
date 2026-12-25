package org.dromara.attendance.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** 打卡记录视图。 */
public record PunchView(
        Long id,
        Long employeeId,
        String employeeName,
        LocalDate workDate,
        LocalTime checkIn,
        LocalTime checkOut,
        Double workHours,
        String source,
        List<LocalTime> punches
) {
}
