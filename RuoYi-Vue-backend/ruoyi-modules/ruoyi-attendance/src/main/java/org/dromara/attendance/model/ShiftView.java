package org.dromara.attendance.model;

import java.time.LocalTime;
import java.util.List;

/**
 * 班次视图（含段与适用部门 id 列表；allDepartments=true 时 departmentIds 为空）。
 */
public record ShiftView(
        Long id,
        String name,
        String code,
        LocalTime startTime,
        LocalTime endTime,
        Double workHours,
        Boolean overnight,
        Integer restMinutes,
        String color,
        Boolean enabled,
        Boolean allDepartments,
        List<Long> departmentIds,
        List<SegmentView> segments,
        String remark
) {

    /** 一段工作时间视图。 */
    public record SegmentView(Integer seq, LocalTime startTime, LocalTime endTime) {
    }
}
