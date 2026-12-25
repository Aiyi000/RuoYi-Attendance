package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.DailyCheckEntity;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.HolidayBalance;
import org.dromara.attendance.domain.LeaveRecord;
import org.dromara.attendance.domain.OvertimeConversionEntity;
import org.dromara.attendance.domain.PunchRecordEntity;
import org.dromara.attendance.domain.ScheduleEntity;
import org.dromara.attendance.mapper.DailyCheckMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.HolidayBalanceMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.LeaveMapper;
import org.dromara.attendance.mapper.OvertimeConversionMapper;
import org.dromara.attendance.mapper.PunchRecordMapper;
import org.dromara.attendance.mapper.ScheduleMapper;
import org.dromara.attendance.model.MonthlyReportView;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 月度报表服务（移植自原考勤系统 ReportService）：部门汇总 / 员工工时 / 逐日明细。
 *
 * <p>权限：普通员工不可看（Controller 权限码不授 STAFF，服务层再拦一层）；
 * 部门负责人只看本部门及下级（请求其他部门直接 403）；超级管理员/人事全看。
 * 逐日明细判定优先用已有核对结果，未核对且非未来日按逐段规则现场推算（不写库），
 * 未来排班日记 PENDING「未到打卡日」不计正常/异常。</p>
 *
 * <p>请假小时/剩余年假已接审批与假期余额（2c，原口径：部门汇总请假小时为
 * 当月已批准请假记录 hours 之和、剩余年假为员工当年余额之和；逐日明细请假日
 * 记 NORMAL「请假（类型名）」、请假小时按天均摊）。</p>
 */
@Service
public class ReportService {

    private final EmployeeMapper employeeMapper;
    private final ScheduleMapper scheduleMapper;
    private final PunchRecordMapper punchMapper;
    private final DailyCheckMapper checkMapper;
    private final OvertimeConversionMapper conversionMapper;
    private final IamDirectoryMapper iamDirectoryMapper;
    private final DailyCheckService checkService;
    private final AttendanceScopeService scope;
    private final LeaveMapper leaveMapper;
    private final HolidayBalanceMapper holidayBalanceMapper;

    public ReportService(EmployeeMapper employeeMapper, ScheduleMapper scheduleMapper,
                         PunchRecordMapper punchMapper, DailyCheckMapper checkMapper,
                         OvertimeConversionMapper conversionMapper,
                         IamDirectoryMapper iamDirectoryMapper,
                         DailyCheckService checkService, AttendanceScopeService scope,
                         LeaveMapper leaveMapper, HolidayBalanceMapper holidayBalanceMapper) {
        this.employeeMapper = employeeMapper;
        this.scheduleMapper = scheduleMapper;
        this.punchMapper = punchMapper;
        this.checkMapper = checkMapper;
        this.conversionMapper = conversionMapper;
        this.iamDirectoryMapper = iamDirectoryMapper;
        this.checkService = checkService;
        this.scope = scope;
        this.leaveMapper = leaveMapper;
        this.holidayBalanceMapper = holidayBalanceMapper;
    }

    /** 部门月度汇总（负责人只看到本部门及下级行）。 */
    public List<MonthlyReportView.DeptRow> monthlyReport(int year, int month) {
        requireReportViewer();
        LocalDate start = LocalDate.of(year, month, 1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        List<EmployeeEntity> employees = reportEmployees(null, null);
        Map<Long, List<EmployeeEntity>> byDept = employees.stream()
                .collect(Collectors.groupingBy(e -> e.getDeptId() == null ? -1L : e.getDeptId(),
                        LinkedHashMap::new, Collectors.toList()));
        List<ScheduleEntity> schedules = schedulesBetween(start, end);
        List<PunchRecordEntity> punches = punchesBetween(start, end);
        List<DailyCheckEntity> checks = checksBetween(start, end);
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);

        List<MonthlyReportView.DeptRow> rows = new ArrayList<>();
        for (Map.Entry<Long, List<EmployeeEntity>> entry : byDept.entrySet()) {
            Set<Long> empIds = entry.getValue().stream()
                    .map(EmployeeEntity::getId).collect(Collectors.toSet());
            double scheduled = schedules.stream()
                    .filter(s -> empIds.contains(s.getEmployeeId()))
                    .mapToDouble(s -> nullToZero(s.getScheduledHours())).sum();
            double actual = punches.stream()
                    .filter(r -> empIds.contains(r.getEmployeeId()))
                    .mapToDouble(r -> nullToZero(r.getWorkHours())).sum();
            List<DailyCheckEntity> deptChecks = checks.stream()
                    .filter(c -> empIds.contains(c.getEmployeeId())).toList();
            long normal = deptChecks.stream().filter(c -> "NORMAL".equals(c.getStatus())).count();
            long abnormal = deptChecks.stream().filter(c -> "ABNORMAL".equals(c.getStatus())).count();
            Long deptId = entry.getKey() < 0 ? null : entry.getKey();
            double leaveHours = leaveMapper.findApprovedInRange(start, end).stream()
                    .filter(l -> empIds.contains(l.getEmployeeId()))
                    .mapToDouble(LeaveRecord::getHours).sum();
            double remainingAnnual = entry.getValue().stream()
                    .mapToDouble(e -> holidayBalanceMapper.findByEmployeeIdAndBalanceYear(e.getId(), year)
                            .map(HolidayBalance::getAnnualRemaining).orElse(0.0)).sum();
            rows.add(new MonthlyReportView.DeptRow(deptId,
                    deptId == null ? "未分部门" : AttendanceSupport.deptName(deptNames, deptId),
                    entry.getValue().size(),
                    round2(scheduled), round2(actual),
                    round2(convertedWorkHours(empIds, start, end)),
                    normal, abnormal, leaveHours, round2(remainingAnnual)));
        }
        rows.sort((a, b) -> a.deptName().compareTo(b.deptName()));
        return rows;
    }

    /** 员工月度工时：排班小时 vs 打卡实际工时（负责人只看本部门及下级）。 */
    public List<MonthlyReportView.EmployeeHoursRow> employeeMonthlyHours(int year, int month) {
        requireReportViewer();
        LocalDate start = LocalDate.of(year, month, 1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        List<EmployeeEntity> employees = reportEmployees(null, null);
        employees.sort(AttendanceSupport.employeeOrder());
        List<ScheduleEntity> schedules = schedulesBetween(start, end);
        List<PunchRecordEntity> punches = punchesBetween(start, end);
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);

        List<MonthlyReportView.EmployeeHoursRow> rows = new ArrayList<>();
        for (EmployeeEntity e : employees) {
            double scheduled = schedules.stream()
                    .filter(s -> e.getId().equals(s.getEmployeeId()))
                    .mapToDouble(s -> nullToZero(s.getScheduledHours())).sum();
            double actual = punches.stream()
                    .filter(r -> e.getId().equals(r.getEmployeeId()))
                    .mapToDouble(r -> nullToZero(r.getWorkHours())).sum();
            rows.add(new MonthlyReportView.EmployeeHoursRow(e.getId(), e.getName(), e.getDeptId(),
                    AttendanceSupport.deptName(deptNames, e.getDeptId()),
                    round2(scheduled), round2(actual),
                    round2(convertedWorkHours(Set.of(e.getId()), start, end))));
        }
        return rows;
    }

    /**
     * 逐日明细：一个考勤组（groupId 为空=全部）× 一个月，可再按 deptId 过滤；
     * 负责人请求范围外部门直接 403，未指定时默认本部门及下级。
     * onlyAbnormal=true 时只保留有异常的员工行（原前端「只看异常」语义下沉到接口）。
     */
    public MonthlyReportView.Detail monthlyDetail(Long groupId, Long deptId,
                                                  int year, int month, boolean onlyAbnormal) {
        requireReportViewer();
        if (!scope.isAllVisible() && deptId != null && !scope.inScopeDept(deptId)) {
            throw new AttendanceException(403, "无权查看其他部门的月度报表");
        }
        LocalDate first = LocalDate.of(year, month, 1);
        LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
        List<EmployeeEntity> employees = reportEmployees(groupId, deptId);
        employees.sort(AttendanceSupport.employeeOrder());
        Set<Long> empIds = employees.stream().map(EmployeeEntity::getId).collect(Collectors.toSet());

        List<LocalDate> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            days.add(d);
        }
        Map<Long, Map<LocalDate, ScheduleEntity>> schedByEmp = byEmployeeDay(
                schedulesBetween(first, last), ScheduleEntity::getEmployeeId, ScheduleEntity::getWorkDate, empIds);
        Map<Long, Map<LocalDate, PunchRecordEntity>> punchByEmp = byEmployeeDay(
                punchesBetween(first, last), PunchRecordEntity::getEmployeeId, PunchRecordEntity::getWorkDate, empIds);
        Map<Long, Map<LocalDate, DailyCheckEntity>> checkByEmp = byEmployeeDay(
                checksBetween(first, last), DailyCheckEntity::getEmployeeId, DailyCheckEntity::getWorkDate, empIds);
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);
        // 已批准请假按员工展开到每一天（原口径）
        Map<Long, Map<LocalDate, LeaveRecord>> leaveByEmp = new HashMap<>();
        for (LeaveRecord leave : leaveMapper.findApprovedInRange(first, last)) {
            if (!empIds.contains(leave.getEmployeeId()) || leave.getStartDate() == null || leave.getEndDate() == null) {
                continue;
            }
            for (LocalDate d = leave.getStartDate(); !d.isAfter(leave.getEndDate()); d = d.plusDays(1)) {
                leaveByEmp.computeIfAbsent(leave.getEmployeeId(), k -> new HashMap<>()).putIfAbsent(d, leave);
            }
        }
        LocalDate today = LocalDate.now();

        List<MonthlyReportView.EmployeeRow> empRows = new ArrayList<>();
        for (EmployeeEntity e : employees) {
            List<MonthlyReportView.Cell> cells = new ArrayList<>();
            double totalScheduled = 0;
            double totalActual = 0;
            long normal = 0;
            long abnormal = 0;
            long late = 0;
            long early = 0;
            long absent = 0;
            double leaveHours = 0;
            for (LocalDate d : days) {
                ScheduleEntity sch = schedByEmp.getOrDefault(e.getId(), Map.of()).get(d);
                PunchRecordEntity rec = punchByEmp.getOrDefault(e.getId(), Map.of()).get(d);
                DailyCheckEntity chk = checkByEmp.getOrDefault(e.getId(), Map.of()).get(d);
                MonthlyReportView.Cell cell;
                if (sch == null) {
                    cell = new MonthlyReportView.Cell(d.toString(), "休", null, null, 0,
                            timeText(rec == null ? null : rec.getCheckIn()),
                            timeText(rec == null ? null : rec.getCheckOut()),
                            rec == null ? 0 : nullToZero(rec.getWorkHours()),
                            "REST", false, "", List.of());
                } else {
                    totalScheduled += nullToZero(sch.getScheduledHours());
                    String shiftName = sch.getShiftName() == null ? "" : sch.getShiftName();
                    String shiftStart = timeText(sch.getStartTime());
                    String shiftEnd = timeText(sch.getEndTime());
                    String checkIn = timeText(rec == null ? null : rec.getCheckIn());
                    String checkOut = timeText(rec == null ? null : rec.getCheckOut());
                    LeaveRecord leave = leaveByEmp.getOrDefault(e.getId(), Map.of()).get(d);
                    if (leave != null) {
                        // 已批准请假覆盖当天：与每日核对一致记正常（请假），实际工时 0（原口径）
                        normal++;
                        leaveHours += leave.getHours() / Math.max(1, leaveDurationDays(leave));
                        cell = new MonthlyReportView.Cell(d.toString(), shiftName, shiftStart, shiftEnd,
                                nullToZero(sch.getScheduledHours()), checkIn, checkOut,
                                0, "NORMAL", false,
                                "请假（" + checkService.leaveTypeName(leave.getType()) + "）", List.of());
                    } else if (chk != null) {
                        totalActual += nullToZero(chk.getActualHours());
                        boolean bad = "ABNORMAL".equals(chk.getStatus());
                        if (bad) {
                            abnormal++;
                        } else {
                            normal++;
                        }
                        cell = new MonthlyReportView.Cell(d.toString(), shiftName, shiftStart, shiftEnd,
                                nullToZero(sch.getScheduledHours()), checkIn, checkOut,
                                nullToZero(chk.getActualHours()), chk.getStatus(), bad,
                                chk.getReason() == null ? "" : chk.getReason(),
                                AttendanceSupport.segmentsFromJson(chk.getSegmentDetailsJson()));
                    } else if (d.isAfter(today)) {
                        cell = new MonthlyReportView.Cell(d.toString(), shiftName, shiftStart, shiftEnd,
                                nullToZero(sch.getScheduledHours()), checkIn, checkOut,
                                0, "PENDING", false, "未到打卡日",
                                SegmentCheck.defsView(checkService.defsOf(sch)));
                    } else {
                        List<LocalTime> punches = rec == null ? List.of()
                                : AttendanceSupport.punchesFromJson(
                                        rec.getPunchesJson(), rec.getCheckIn(), rec.getCheckOut());
                        SegmentCheck.DayResult verdict = SegmentCheck.evaluate(
                                checkService.defsOf(sch), punches, d,
                                checkService.lateTolerance(), checkService.earlyTolerance());
                        totalActual += verdict.actualHours();
                        boolean bad = "ABNORMAL".equals(verdict.status());
                        if (bad) {
                            abnormal++;
                        } else {
                            normal++;
                        }
                        cell = new MonthlyReportView.Cell(d.toString(), shiftName, shiftStart, shiftEnd,
                                nullToZero(sch.getScheduledHours()), checkIn, checkOut,
                                verdict.actualHours(), verdict.status(), bad,
                                verdict.reason(), verdict.segments());
                    }
                }
                // 汇总口径（原系统）：原因含迟到/早退/缺勤分别计数，一天可同时计迟到与早退
                if (cell.reason().contains("迟到")) {
                    late++;
                }
                if (cell.reason().contains("早退")) {
                    early++;
                }
                if (cell.reason().contains("缺勤")) {
                    absent++;
                }
                cells.add(cell);
            }
            if (onlyAbnormal && abnormal == 0) {
                continue;
            }
            empRows.add(new MonthlyReportView.EmployeeRow(e.getId(), e.getName(), e.getDeptId(),
                    AttendanceSupport.deptName(deptNames, e.getDeptId()),
                    round2(totalScheduled), round2(totalActual),
                    round2(convertedWorkHours(Set.of(e.getId()), first, last)),
                    normal, abnormal, late, early, absent, round2(leaveHours),
                    round2(holidayBalanceMapper.findByEmployeeIdAndBalanceYear(e.getId(), year)
                            .map(HolidayBalance::getAnnualRemaining).orElse(0.0)), cells));
        }
        return new MonthlyReportView.Detail(groupId, deptId, year, month,
                days.stream().map(LocalDate::toString).toList(), empRows);
    }

    /** 请假跨度天数（起止含两端，原口径）。 */
    private static long leaveDurationDays(LeaveRecord leave) {
        if (leave.getStartDate() == null || leave.getEndDate() == null) {
            return 1;
        }
        return java.time.temporal.ChronoUnit.DAYS.between(leave.getStartDate(), leave.getEndDate()) + 1;
    }

    /** 月报查看总闸：超级管理员/人事/部门负责人可看，普通员工 403（原 requireAdminHrOrDeptManager）。 */
    private void requireReportViewer() {
        if (scope.isAdminOrHr() || scope.isDeptManager()) {
            return;
        }
        throw new AttendanceException(403, "普通员工无权查看此内容");
    }

    /** 报表员工集：组/部门过滤 + 数据范围（全部可见不滤、负责人本部门及下级）。 */
    private List<EmployeeEntity> reportEmployees(Long groupId, Long deptId) {
        LambdaQueryWrapper<EmployeeEntity> query = new LambdaQueryWrapper<>();
        if (groupId != null && groupId == -1L) {
            // -1=未分组（与排班 grid 口径一致，阶段 3b 补齐）
            query.isNull(EmployeeEntity::getGroupId);
        } else if (groupId != null) {
            query.eq(EmployeeEntity::getGroupId, groupId);
        }
        if (deptId != null) {
            query.eq(EmployeeEntity::getDeptId, deptId);
        }
        List<EmployeeEntity> employees = new ArrayList<>(employeeMapper.selectList(query));
        if (!scope.isAllVisible()) {
            Set<Long> deptIds = scope.deptScopeIds();
            employees = employees.stream()
                    .filter(e -> e.getDeptId() != null && deptIds != null && deptIds.contains(e.getDeptId()))
                    .collect(Collectors.toCollection(ArrayList::new));
        }
        return employees;
    }

    /** 本月已处理加班转工时之和（workDate 落当月、DECIDED 行 workHours，原口径）。 */
    private double convertedWorkHours(Set<Long> empIds, LocalDate start, LocalDate end) {
        if (empIds.isEmpty()) {
            return 0;
        }
        return conversionMapper.selectList(new LambdaQueryWrapper<OvertimeConversionEntity>()
                        .eq(OvertimeConversionEntity::getStatus, "DECIDED")
                        .ge(OvertimeConversionEntity::getWorkDate, start)
                        .le(OvertimeConversionEntity::getWorkDate, end))
                .stream()
                .filter(c -> empIds.contains(c.getEmployeeId()))
                .mapToDouble(c -> nullToZero(c.getWorkHours()))
                .sum();
    }

    private List<ScheduleEntity> schedulesBetween(LocalDate first, LocalDate last) {
        return scheduleMapper.selectList(new LambdaQueryWrapper<ScheduleEntity>()
                .ge(ScheduleEntity::getWorkDate, first).le(ScheduleEntity::getWorkDate, last));
    }

    private List<PunchRecordEntity> punchesBetween(LocalDate first, LocalDate last) {
        return punchMapper.selectList(new LambdaQueryWrapper<PunchRecordEntity>()
                .ge(PunchRecordEntity::getWorkDate, first).le(PunchRecordEntity::getWorkDate, last));
    }

    private List<DailyCheckEntity> checksBetween(LocalDate first, LocalDate last) {
        return checkMapper.selectList(new LambdaQueryWrapper<DailyCheckEntity>()
                .ge(DailyCheckEntity::getWorkDate, first).le(DailyCheckEntity::getWorkDate, last));
    }

    private static <T> Map<Long, Map<LocalDate, T>> byEmployeeDay(
            List<T> rows,
            java.util.function.Function<T, Long> employeeId,
            java.util.function.Function<T, LocalDate> workDate,
            Set<Long> empIds) {
        Map<Long, Map<LocalDate, T>> byEmp = new HashMap<>();
        for (T row : rows) {
            if (empIds.contains(employeeId.apply(row))) {
                byEmp.computeIfAbsent(employeeId.apply(row), k -> new HashMap<>())
                        .put(workDate.apply(row), row);
            }
        }
        return byEmp;
    }

    private static String timeText(LocalTime time) {
        return time == null ? null : time.toString();
    }

    private static double nullToZero(Double value) {
        return value == null ? 0 : value;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
