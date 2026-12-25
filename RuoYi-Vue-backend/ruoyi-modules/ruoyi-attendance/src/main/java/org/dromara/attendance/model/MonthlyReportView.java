package org.dromara.attendance.model;

import org.dromara.attendance.service.SegmentCheck;
import java.util.List;

/** 月度报表视图集合（部门汇总 / 员工工时 / 逐日明细，口径对齐原 ReportService）。 */
public final class MonthlyReportView {

    private MonthlyReportView() {
    }

    /** 部门月度汇总行。leaveHours/remainingAnnualLeaveHours 待假期阶段接入（本阶段为 0）。 */
    public record DeptRow(
            Long deptId,
            String deptName,
            int employeeCount,
            double scheduledHours,
            double actualHours,
            double convertedWorkHours,
            long normalCount,
            long abnormalCount,
            double leaveHours,
            double remainingAnnualLeaveHours
    ) {
    }

    /** 员工月度工时行（排班 vs 打卡实际 vs 加班转工时）。 */
    public record EmployeeHoursRow(
            Long employeeId,
            String name,
            Long deptId,
            String deptName,
            double scheduledHours,
            double actualHours,
            double convertedWorkHours
    ) {
    }

    /** 逐日明细（一个考勤组 × 一个月，可再按部门过滤）。 */
    public record Detail(
            Long groupId,
            Long deptId,
            int year,
            int month,
            List<String> days,
            List<EmployeeRow> employees
    ) {
    }

    /** 逐日明细员工行（汇总优先：每人一行汇总 + 逐日格子）。 */
    public record EmployeeRow(
            Long employeeId,
            String name,
            Long deptId,
            String deptName,
            double totalScheduledHours,
            double totalActualHours,
            double convertedWorkHours,
            long normalCount,
            long abnormalCount,
            long lateCount,
            long earlyCount,
            long absentCount,
            double leaveHours,
            double remainingAnnualLeaveHours,
            List<Cell> cells
    ) {
    }

    /**
     * 逐日格子：status 为 NORMAL/ABNORMAL/REST（无排班）/PENDING（未到打卡日），
     * 后两者仅展示不落库；mismatch=true 表示打卡与排班不匹配（标红）。
     */
    public record Cell(
            String date,
            String shiftName,
            String shiftStart,
            String shiftEnd,
            double scheduledHours,
            String checkIn,
            String checkOut,
            double actualHours,
            String status,
            boolean mismatch,
            String reason,
            List<SegmentCheck.SegResult> segments
    ) {
    }
}
