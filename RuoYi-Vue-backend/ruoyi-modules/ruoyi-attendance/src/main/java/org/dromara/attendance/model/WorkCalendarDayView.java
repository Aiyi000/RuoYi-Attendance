package org.dromara.attendance.model;

import org.dromara.attendance.domain.WorkCalendarDayEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 工作日历例外日期展示视图。
 */
public record WorkCalendarDayView(
        Long id,
        LocalDate calDate,
        String dayType,
        String name,
        boolean statutory,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static WorkCalendarDayView of(WorkCalendarDayEntity entity) {
        return new WorkCalendarDayView(
                entity.getId(),
                entity.getCalDate(),
                entity.getDayType(),
                entity.getName(),
                Boolean.TRUE.equals(entity.getStatutory()),
                entity.getCreateTime(),
                entity.getUpdateTime());
    }
}
