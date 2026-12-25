package org.dromara.attendance.model;

import org.dromara.attendance.service.SegmentCheck;
import java.time.LocalDate;
import java.util.List;

/** 每日核对结果视图（status 仅 NORMAL/ABNORMAL，segments 为逐段明细）。 */
public record DailyCheckView(
        Long id,
        Long employeeId,
        String employeeName,
        Long deptId,
        String deptName,
        LocalDate workDate,
        String status,
        String reason,
        Double scheduledHours,
        Double actualHours,
        List<SegmentCheck.SegResult> segments
) {
}
