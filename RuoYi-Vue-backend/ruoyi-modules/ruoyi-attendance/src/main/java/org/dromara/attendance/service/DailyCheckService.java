package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.dromara.attendance.domain.DailyCheckEntity;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.LeaveRecord;
import org.dromara.attendance.domain.LeaveType;
import org.dromara.attendance.domain.PunchRecordEntity;
import org.dromara.attendance.domain.ScheduleEntity;
import org.dromara.attendance.domain.ShiftEntity;
import org.dromara.attendance.mapper.DailyCheckMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.LeaveMapper;
import org.dromara.attendance.mapper.LeaveTypeMapper;
import org.dromara.attendance.mapper.PunchRecordMapper;
import org.dromara.attendance.mapper.ScheduleMapper;
import org.dromara.attendance.mapper.ShiftMapper;
import org.dromara.attendance.model.DailyCheckView;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 每日核对服务（移植自原考勤系统 DailyCheckService）：以排班为驱动逐人逐段判定，
 * 结果一员工一天一行、重跑复用旧行更新（幂等 upsert）。
 *
 * <p>与原系统的差异（阶段取舍）：原系统核对前先同步当日打卡（Mock/钉钉），
 * 本阶段打卡靠手动录入，同步阶段 2d 再接。已批准请假整天豁免已接（2c）：
 * 请假覆盖当天记 NORMAL「请假（类型名）」、实际工时 0，与原系统一致。</p>
 */
@Service
public class DailyCheckService {

    private final ScheduleMapper scheduleMapper;
    private final PunchRecordMapper punchMapper;
    private final DailyCheckMapper checkMapper;
    private final EmployeeMapper employeeMapper;
    private final ShiftMapper shiftMapper;
    private final IamDirectoryMapper iamDirectoryMapper;
    private final ShiftService shiftService;
    private final AttendanceScopeService scope;
    private final LeaveMapper leaveMapper;
    private final LeaveTypeMapper leaveTypeMapper;

    @Value("${attendance.check.late-tolerance-minutes:15}")
    private int lateTolerance;

    @Value("${attendance.check.early-tolerance-minutes:15}")
    private int earlyTolerance;

    public DailyCheckService(ScheduleMapper scheduleMapper, PunchRecordMapper punchMapper,
                             DailyCheckMapper checkMapper, EmployeeMapper employeeMapper,
                             ShiftMapper shiftMapper, IamDirectoryMapper iamDirectoryMapper,
                             ShiftService shiftService, AttendanceScopeService scope,
                             LeaveMapper leaveMapper, LeaveTypeMapper leaveTypeMapper) {
        this.scheduleMapper = scheduleMapper;
        this.punchMapper = punchMapper;
        this.checkMapper = checkMapper;
        this.employeeMapper = employeeMapper;
        this.shiftMapper = shiftMapper;
        this.iamDirectoryMapper = iamDirectoryMapper;
        this.shiftService = shiftService;
        this.scope = scope;
        this.leaveMapper = leaveMapper;
        this.leaveTypeMapper = leaveTypeMapper;
    }

    /** 某日核对结果（范围过滤：负责人本部门及下级、员工仅自己）。 */
    public List<DailyCheckView> list(LocalDate date) {
        Set<Long> scoped = scope.scopedEmployeeIds();
        return checkMapper.selectList(new LambdaQueryWrapper<DailyCheckEntity>()
                        .eq(DailyCheckEntity::getWorkDate, date)
                        .orderByAsc(DailyCheckEntity::getEmployeeId))
                .stream()
                .filter(c -> scoped == null || scoped.contains(c.getEmployeeId()))
                .map(this::toView)
                .toList();
    }

    /** 手动触发核对：范围由当前用户数据范围决定（超管/人事全员、负责人本部门及下级、员工仅自己）。 */
    @Transactional
    public List<DailyCheckView> runForCurrentUser(LocalDate date) {
        return runCheck(date, scope.scopedEmployeeIds());
    }

    /**
     * 核对某日全部排班（employeeIds 为 null=全部，空集=谁都不核对，原口径）。
     * 定时任务无登录上下文调用本方法（null 全员）。
     */
    @Transactional
    public List<DailyCheckView> runCheck(LocalDate date, Set<Long> employeeIds) {
        List<ScheduleEntity> schedules = scheduleMapper.selectList(
                new LambdaQueryWrapper<ScheduleEntity>()
                        .eq(ScheduleEntity::getWorkDate, date)
                        .orderByAsc(ScheduleEntity::getEmployeeId));
        Map<Long, PunchRecordEntity> punchesByEmp = new HashMap<>();
        for (PunchRecordEntity record : punchMapper.selectList(
                new LambdaQueryWrapper<PunchRecordEntity>().eq(PunchRecordEntity::getWorkDate, date))) {
            punchesByEmp.put(record.getEmployeeId(), record);
        }

        List<DailyCheckView> out = new ArrayList<>();
        for (ScheduleEntity schedule : schedules) {
            if (employeeIds != null && !employeeIds.contains(schedule.getEmployeeId())) {
                continue;
            }
            // 已批准请假覆盖当天 -> 正常（请假），实际工时 0（原口径，优先于逐段判定）
            List<LeaveRecord> leaves = leaveMapper.findApprovedOnDate(schedule.getEmployeeId(), date);
            if (!leaves.isEmpty()) {
                DailyCheckEntity result = upsertResult(schedule, date, "NORMAL",
                        "请假（" + leaveTypeName(leaves.get(0).getType()) + "）", 0, null);
                out.add(toView(result));
                continue;
            }
            PunchRecordEntity record = punchesByEmp.get(schedule.getEmployeeId());
            List<LocalTime> punches = record == null ? List.of()
                    : AttendanceSupport.punchesFromJson(
                            record.getPunchesJson(), record.getCheckIn(), record.getCheckOut());
            SegmentCheck.DayResult verdict = SegmentCheck.evaluate(
                    defsOf(schedule), punches, date, lateTolerance, earlyTolerance);

            DailyCheckEntity result = upsertResult(schedule, date, verdict.status(), verdict.reason(),
                    verdict.actualHours(), AttendanceSupport.segmentsToJson(verdict.segments()));
            out.add(toView(result));
        }
        return out;
    }


    /** 核对结果幂等 upsert（一员工一天一行，重跑复用旧行；显式 set 防 updateById 跳过 null）。 */
    private DailyCheckEntity upsertResult(ScheduleEntity schedule, LocalDate date, String status,
                                          String reason, double actualHours, String segmentDetailsJson) {
        DailyCheckEntity result = checkMapper.selectOne(new LambdaQueryWrapper<DailyCheckEntity>()
                .eq(DailyCheckEntity::getEmployeeId, schedule.getEmployeeId())
                .eq(DailyCheckEntity::getWorkDate, date)
                .last("LIMIT 1"));
        if (result == null) {
            result = new DailyCheckEntity();
            result.setEmployeeId(schedule.getEmployeeId());
            result.setWorkDate(date);
        }
        result.setStatus(status);
        result.setReason(reason);
        result.setScheduledHours(schedule.getScheduledHours());
        result.setActualHours(actualHours);
        result.setSegmentDetailsJson(segmentDetailsJson);
        if (result.getId() == null) {
            checkMapper.insert(result);
        } else {
            checkMapper.update(null, new LambdaUpdateWrapper<DailyCheckEntity>()
                    .eq(DailyCheckEntity::getId, result.getId())
                    .set(DailyCheckEntity::getStatus, result.getStatus())
                    .set(DailyCheckEntity::getReason, result.getReason())
                    .set(DailyCheckEntity::getScheduledHours, result.getScheduledHours())
                    .set(DailyCheckEntity::getActualHours, result.getActualHours())
                    .set(DailyCheckEntity::getSegmentDetailsJson, result.getSegmentDetailsJson()));
        }
        return result;
    }

    /** 假期类型名（查不到回落编码本身，原口径）。 */
    String leaveTypeName(String code) {
        if (code == null) {
            return "";
        }
        LeaveType type = leaveTypeMapper.findByCode(code).orElse(null);
        return type == null || type.getName() == null ? code : type.getName();
    }

    /** 排班对应的段定义：有班次用班次现行段（改班次后重跑按新段判定，原口径），否则排班起止拼一段。 */
    List<SegmentCheck.SegDef> defsOf(ScheduleEntity schedule) {
        if (schedule.getShiftId() != null) {
            ShiftEntity shift = shiftMapper.selectById(schedule.getShiftId());
            if (shift != null) {
                return SegmentCheck.segmentsOf(shift, shiftService.segmentsOf(shift.getId()));
            }
        }
        return SegmentCheck.singleSegment(schedule.getStartTime(), schedule.getEndTime());
    }

    int lateTolerance() {
        return lateTolerance;
    }

    int earlyTolerance() {
        return earlyTolerance;
    }

    private DailyCheckView toView(DailyCheckEntity check) {
        EmployeeEntity employee = employeeMapper.selectById(check.getEmployeeId());
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);
        return new DailyCheckView(check.getId(), check.getEmployeeId(),
                employee == null ? "" : employee.getName(),
                employee == null ? null : employee.getDeptId(),
                employee == null ? "" : AttendanceSupport.deptName(deptNames, employee.getDeptId()),
                check.getWorkDate(), check.getStatus(), check.getReason(),
                check.getScheduledHours(), check.getActualHours(),
                AttendanceSupport.segmentsFromJson(check.getSegmentDetailsJson()));
    }
}
