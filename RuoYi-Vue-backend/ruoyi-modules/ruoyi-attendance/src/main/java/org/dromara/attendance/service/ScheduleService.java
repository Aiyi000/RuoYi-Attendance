package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.ScheduleEntity;
import org.dromara.attendance.domain.ShiftEntity;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.ScheduleMapper;
import org.dromara.attendance.mapper.ShiftMapper;
import org.dromara.attendance.model.BatchScheduleCommand;
import org.dromara.attendance.model.MonthGridView;
import org.dromara.attendance.model.ReorderEmployeesCommand;
import org.dromara.attendance.model.SaveMonthGridCommand;
import org.dromara.attendance.model.SaveMonthGridResult;
import org.dromara.attendance.model.ScheduleView;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 排班服务：月度排班表（查询/整月原子保存）+ 批量排班 + 员工行顺序
 * （逻辑移植自原考勤系统 ScheduleService/ScheduleController）。
 *
 * <p>权限口径严格对齐原系统：超级管理员全可；部门负责人只改本部门及下级
 * （平台部门树口径，原系统扁平部门只含本部门）；<b>人事不可改任何部门排班，
 * 即使兼任部门负责人也不行</b>（写接口按角色拦，不只看数据范围）；
 * 普通员工只看自己一行、不可写。</p>
 */
@Service
public class ScheduleService {

    private final ScheduleMapper scheduleMapper;
    private final ShiftMapper shiftMapper;
    private final EmployeeMapper employeeMapper;
    private final IamDirectoryMapper iamDirectoryMapper;
    private final ShiftService shiftService;
    private final WorkCalendarService workCalendar;
    private final AttendanceScopeService scope;

    public ScheduleService(ScheduleMapper scheduleMapper, ShiftMapper shiftMapper,
                           EmployeeMapper employeeMapper, IamDirectoryMapper iamDirectoryMapper,
                           ShiftService shiftService, WorkCalendarService workCalendar,
                           AttendanceScopeService scope) {
        this.scheduleMapper = scheduleMapper;
        this.shiftMapper = shiftMapper;
        this.employeeMapper = employeeMapper;
        this.iamDirectoryMapper = iamDirectoryMapper;
        this.shiftService = shiftService;
        this.workCalendar = workCalendar;
        this.scope = scope;
    }

    /**
     * 排班写权限总闸：超级管理员放行；人事一律拒绝（含兼任负责人，原系统规则）；
     * 部门负责人放行（具体员工范围再逐个校验）；其余拒绝。
     */
    public void requireScheduleWriter() {
        if (scope.isSuperAdmin()) {
            return;
        }
        if (scope.isHr()) {
            throw new AttendanceException(403, "人事不可修改排班（兼任部门负责人也不行）");
        }
        if (scope.isDeptManager()) {
            return;
        }
        throw new AttendanceException(403, "无权修改排班");
    }

    /** 排班列表（按日期/员工过滤，范围过滤：负责人本部门及下级、员工仅自己）。 */
    public List<ScheduleView> list(LocalDate date, Long employeeId) {
        if (employeeId != null) {
            scope.requireEmployeeInScope(employeeId);
        }
        LambdaQueryWrapper<ScheduleEntity> query = new LambdaQueryWrapper<>();
        if (date != null) {
            query.eq(ScheduleEntity::getWorkDate, date);
        }
        if (employeeId != null) {
            query.eq(ScheduleEntity::getEmployeeId, employeeId);
        }
        query.orderByAsc(ScheduleEntity::getWorkDate).orderByAsc(ScheduleEntity::getEmployeeId);
        Set<Long> scoped = scope.scopedEmployeeIds();
        return scheduleMapper.selectList(query).stream()
                .filter(s -> scoped == null || scoped.contains(s.getEmployeeId()))
                .map(ScheduleService::toView)
                .toList();
    }

    /**
     * 月度排班表：一个考勤组（groupId 为空=全部员工）× 一个月。
     * 部门负责人只看到本部门及下级员工，普通员工只看到自己一行。
     */
    public MonthGridView monthGrid(Long groupId, int year, int month) {
        LocalDate first = LocalDate.of(year, month, 1);
        LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
        List<EmployeeEntity> employees = visibleEmployees(groupId);
        employees.sort(AttendanceSupport.employeeOrder());
        Set<Long> empIds = new HashSet<>();
        employees.forEach(e -> empIds.add(e.getId()));

        List<String> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            days.add(d.toString());
        }
        Map<String, Map<String, Long>> cells = new LinkedHashMap<>();
        for (EmployeeEntity e : employees) {
            cells.put(e.getId().toString(), new LinkedHashMap<>());
        }
        for (ScheduleEntity s : schedulesBetween(first, last)) {
            if (empIds.contains(s.getEmployeeId())) {
                cells.computeIfAbsent(s.getEmployeeId().toString(), k -> new LinkedHashMap<>())
                        .put(s.getWorkDate().toString(), s.getShiftId());
            }
        }
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);
        return new MonthGridView(groupId, year, month, days,
                employees.stream().map(e -> new MonthGridView.EmployeeRow(
                        e.getId(), e.getName(), e.getDeptId(),
                        AttendanceSupport.deptName(deptNames, e.getDeptId()), e.getGroupId())).toList(),
                shiftService.listEnabled(null),
                cells);
    }

    /**
     * 整月排班保存（原子）：cells 是目标员工该月完整状态，shiftId 为空=休息不建排班。
     * 先全量校验再清空重写，校验失败已有排班原样保留；部门负责人只清空/写入
     * 本部门及下级员工，其他部门当月排班不受影响，cells 出现范围外员工直接拒绝。
     */
    @Transactional
    public SaveMonthGridResult saveMonthGrid(SaveMonthGridCommand cmd) {
        requireScheduleWriter();
        LocalDate first = LocalDate.of(cmd.year(), cmd.month(), 1);
        LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
        List<EmployeeEntity> employees = writableEmployees(cmd.groupId());
        Map<Long, EmployeeEntity> employeesById = new HashMap<>();
        employees.forEach(e -> employeesById.put(e.getId(), e));
        Map<Long, ShiftEntity> shifts = new HashMap<>();
        shiftMapper.selectList(null).forEach(s -> shifts.put(s.getId(), s));
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);

        // 同一格重复出现以后一条为准（防御，避免撞一员工一天一行口径）
        Map<String, SaveMonthGridCommand.Cell> deduped = new LinkedHashMap<>();
        for (SaveMonthGridCommand.Cell cell : cmd.cells() == null ? List.<SaveMonthGridCommand.Cell>of() : cmd.cells()) {
            deduped.put(cell.employeeId() + "|" + cell.date(), cell);
        }
        List<SaveMonthGridCommand.Cell> cells = new ArrayList<>(deduped.values());

        for (SaveMonthGridCommand.Cell cell : cells) {
            if (cell.shiftId() == null) {
                continue;
            }
            EmployeeEntity emp = employeesById.get(cell.employeeId());
            if (emp == null) {
                if (scope.isDeptManager() && !scope.isSuperAdmin()) {
                    throw new AttendanceException(403, "员工 " + cell.employeeId() + " 不属于您管理的部门，无权为其排班");
                }
                throw badRequest("员工 " + cell.employeeId() + " 不属于考勤组 " + cmd.groupId());
            }
            if (cell.date().isBefore(first) || cell.date().isAfter(last)) {
                throw badRequest("日期 " + cell.date() + " 不在 " + cmd.year() + "-" + cmd.month() + " 内");
            }
            ShiftEntity shift = shifts.get(cell.shiftId());
            if (shift == null) {
                throw badRequest("班次不存在：id=" + cell.shiftId());
            }
            if (!Boolean.TRUE.equals(shift.getEnabled())) {
                throw badRequest("班次 " + shift.getName() + " 已停用，不能排班");
            }
            if (!shiftService.isAvailableForDept(shift, emp.getDeptId())) {
                throw badRequest("班次 " + shift.getName() + " 不适用于 "
                        + AttendanceSupport.deptName(deptNames, emp.getDeptId())
                        + "，不能排给 " + emp.getName());
            }
        }

        Map<Long, Map<LocalDate, String>> oldState = snapshot(employeesById.keySet(), first, last);
        for (ScheduleEntity s : schedulesBetween(first, last)) {
            if (employeesById.containsKey(s.getEmployeeId())) {
                scheduleMapper.deleteById(s.getId());
            }
        }
        Map<Long, Map<LocalDate, String>> newState = new HashMap<>();
        int created = 0;
        for (SaveMonthGridCommand.Cell cell : cells) {
            if (cell.shiftId() == null) {
                continue;
            }
            ShiftEntity shift = shifts.get(cell.shiftId());
            ScheduleEntity s = new ScheduleEntity();
            s.setEmployeeId(cell.employeeId());
            s.setWorkDate(cell.date());
            s.setShiftId(shift.getId());
            s.setShiftName(shift.getName());
            s.setStartTime(shift.getStartTime());
            s.setEndTime(shift.getEndTime());
            s.setScheduledHours(shift.getWorkHours());
            scheduleMapper.insert(s);
            created++;
            newState.computeIfAbsent(cell.employeeId(), k -> new HashMap<>())
                    .put(cell.date(), shift.getName());
        }
        List<SaveMonthGridResult.Change> changes =
                diff(oldState, newState, employeesById, deptNames, first, last);
        return new SaveMonthGridResult(cmd.groupId(), cmd.year(), cmd.month(),
                employees.size(), created, changes.size(), changes);
    }

    /**
     * 批量排班：按 shiftId（或 shiftName/手工起止）给一批员工在日期范围内排班，
     * skipRestDay 时跳过休息日（节假日历判定）；同员工同日已有排班则覆盖更新。
     */
    @Transactional
    public List<ScheduleView> batch(BatchScheduleCommand cmd) {
        requireScheduleWriter();
        if (cmd.endDate().isBefore(cmd.startDate())) {
            return List.of();
        }
        scope.requireEmployeesInScope(cmd.employeeIds());

        Long shiftId = null;
        String shiftName = cmd.shiftName();
        LocalTime startTime = cmd.startTime();
        LocalTime endTime = cmd.endTime();
        double hours;
        ShiftEntity shift = null;
        if (cmd.shiftId() != null) {
            shift = shiftService.requireShift(cmd.shiftId());
        } else if (shiftName != null && !shiftName.isBlank()) {
            shift = shiftMapper.selectOne(new LambdaQueryWrapper<ShiftEntity>()
                    .eq(ShiftEntity::getName, shiftName).last("LIMIT 1"));
        }
        if (shift != null) {
            validateShiftForEmployees(shift, cmd.employeeIds());
            shiftId = shift.getId();
            shiftName = shift.getName();
            startTime = shift.getStartTime();
            endTime = shift.getEndTime();
            hours = shift.getWorkHours() == null ? 0 : shift.getWorkHours();
        } else {
            if (shiftName == null || shiftName.isBlank()) {
                shiftName = "白班";
            }
            if (startTime == null) {
                startTime = LocalTime.of(9, 0);
            }
            if (endTime == null) {
                endTime = LocalTime.of(18, 0);
            }
            hours = ShiftService.calcWorkHours(startTime, endTime, 0);
        }

        boolean skipRestDay = cmd.skipRestDay() == null || cmd.skipRestDay();
        List<ScheduleView> out = new ArrayList<>();
        for (LocalDate d = cmd.startDate(); !d.isAfter(cmd.endDate()); d = d.plusDays(1)) {
            if (skipRestDay && workCalendar.isRestDay(d)) {
                continue;
            }
            for (Long empId : cmd.employeeIds()) {
                ScheduleEntity s = scheduleMapper.selectOne(new LambdaQueryWrapper<ScheduleEntity>()
                        .eq(ScheduleEntity::getEmployeeId, empId)
                        .eq(ScheduleEntity::getWorkDate, d)
                        .last("LIMIT 1"));
                if (s == null) {
                    s = new ScheduleEntity();
                    s.setEmployeeId(empId);
                    s.setWorkDate(d);
                }
                s.setShiftId(shiftId);
                s.setShiftName(shiftName);
                s.setStartTime(startTime);
                s.setEndTime(endTime);
                s.setScheduledHours(hours);
                if (s.getId() == null) {
                    scheduleMapper.insert(s);
                } else {
                    // shiftId 可能由有变无（手工排班覆盖），显式回写全部字段防 updateById 跳 null
                    scheduleMapper.update(null, new LambdaUpdateWrapper<ScheduleEntity>()
                            .eq(ScheduleEntity::getId, s.getId())
                            .set(ScheduleEntity::getShiftId, shiftId)
                            .set(ScheduleEntity::getShiftName, shiftName)
                            .set(ScheduleEntity::getStartTime, startTime)
                            .set(ScheduleEntity::getEndTime, endTime)
                            .set(ScheduleEntity::getScheduledHours, hours));
                }
                out.add(toView(s));
            }
        }
        return out;
    }

    /** 批量排班前校验：班次必须适用于每个目标员工所在部门。 */
    public void validateShiftForEmployees(ShiftEntity shift, List<Long> employeeIds) {
        if (shift == null) {
            return;
        }
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);
        for (Long id : employeeIds) {
            EmployeeEntity e = employeeMapper.selectById(id);
            if (e == null) {
                continue;
            }
            if (!shiftService.isAvailableForDept(shift, e.getDeptId())) {
                throw badRequest("班次 " + shift.getName() + " 不适用于 "
                        + AttendanceSupport.deptName(deptNames, e.getDeptId())
                        + "，不能排给 " + e.getName());
            }
        }
    }

    /**
     * 调整某部门员工行顺序：仅超级管理员与该部门负责人（人事不可，含兼任负责人）；
     * 未列出的该部门员工排到列表之后（保持原相对顺序）。
     */
    @Transactional
    public void reorder(ReorderEmployeesCommand cmd) {
        requireScheduleWriter();
        if (!scope.isSuperAdmin()) {
            Set<Long> deptIds = scope.deptScopeIds();
            if (deptIds == null || !deptIds.contains(cmd.deptId())) {
                throw new AttendanceException(403, "仅管理员与该部门负责人可调整本部门员工顺序");
            }
        }
        List<Long> ids = cmd.employeeIds() == null ? List.of() : cmd.employeeIds();
        if (ids.size() != new HashSet<>(ids).size()) {
            throw badRequest("员工 id 不能重复");
        }
        List<EmployeeEntity> deptEmps = employeeMapper.selectList(
                new LambdaQueryWrapper<EmployeeEntity>().eq(EmployeeEntity::getDeptId, cmd.deptId()));
        Set<Long> deptEmpIds = new HashSet<>();
        deptEmps.forEach(e -> deptEmpIds.add(e.getId()));
        Map<Long, String> deptNames = AttendanceSupport.deptNames(iamDirectoryMapper);
        for (Long id : ids) {
            if (!deptEmpIds.contains(id)) {
                throw badRequest("员工 " + id + " 不属于 "
                        + AttendanceSupport.deptName(deptNames, cmd.deptId()));
            }
        }
        int order = 0;
        for (Long id : ids) {
            updateSortOrder(id, order++);
        }
        deptEmps.sort(AttendanceSupport.employeeOrder());
        for (EmployeeEntity e : deptEmps) {
            if (!ids.contains(e.getId())) {
                updateSortOrder(e.getId(), order++);
            }
        }
    }

    /** 班次是否已被排班引用（班次删除校验用，2a 遗留本阶段补上）。 */
    public boolean isShiftReferenced(Long shiftId) {
        return scheduleMapper.selectCount(new LambdaQueryWrapper<ScheduleEntity>()
                .eq(ScheduleEntity::getShiftId, shiftId)) > 0;
    }

    private void updateSortOrder(Long employeeId, int sortOrder) {
        employeeMapper.update(null, new LambdaUpdateWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getId, employeeId)
                .set(EmployeeEntity::getSortOrder, sortOrder));
    }

    /** 可见员工：考勤组过滤 + 数据范围过滤（全部可见/部门范围/仅本人）。 */
    private List<EmployeeEntity> visibleEmployees(Long groupId) {
        List<EmployeeEntity> employees = groupEmployees(groupId);
        return new ArrayList<>(scope.filterEmployees(employees));
    }

    /** 可写员工：组内员工中当前用户有权排班的（超管全部；负责人本部门及下级）。 */
    private List<EmployeeEntity> writableEmployees(Long groupId) {
        List<EmployeeEntity> employees = groupEmployees(groupId);
        if (scope.isSuperAdmin()) {
            return employees;
        }
        Set<Long> deptIds = scope.deptScopeIds();
        if (deptIds == null) {
            return employees;
        }
        return employees.stream()
                .filter(e -> e.getDeptId() != null && deptIds.contains(e.getDeptId()))
                .toList();
    }

    /** groupId 为空=全部员工；-1=未分组（阶段 3b 补齐 3a 记录的筛选缺口）；其余=具体考勤组。 */
    private List<EmployeeEntity> groupEmployees(Long groupId) {
        if (groupId == null) {
            return employeeMapper.selectList(null);
        }
        if (groupId == -1L) {
            return employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                    .isNull(EmployeeEntity::getGroupId));
        }
        return employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getGroupId, groupId));
    }

    private List<ScheduleEntity> schedulesBetween(LocalDate first, LocalDate last) {
        return scheduleMapper.selectList(new LambdaQueryWrapper<ScheduleEntity>()
                .ge(ScheduleEntity::getWorkDate, first)
                .le(ScheduleEntity::getWorkDate, last));
    }

    private Map<Long, Map<LocalDate, String>> snapshot(Set<Long> empIds, LocalDate first, LocalDate last) {
        Map<Long, Map<LocalDate, String>> state = new HashMap<>();
        for (ScheduleEntity s : schedulesBetween(first, last)) {
            if (empIds.contains(s.getEmployeeId())) {
                state.computeIfAbsent(s.getEmployeeId(), k -> new HashMap<>())
                        .put(s.getWorkDate(), s.getShiftName());
            }
        }
        return state;
    }

    private List<SaveMonthGridResult.Change> diff(Map<Long, Map<LocalDate, String>> oldState,
                                                  Map<Long, Map<LocalDate, String>> newState,
                                                  Map<Long, EmployeeEntity> employeesById,
                                                  Map<Long, String> deptNames,
                                                  LocalDate first, LocalDate last) {
        List<SaveMonthGridResult.Change> changes = new ArrayList<>();
        List<EmployeeEntity> employees = new ArrayList<>(employeesById.values());
        employees.sort(AttendanceSupport.employeeOrder());
        for (EmployeeEntity emp : employees) {
            for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
                String oldName = oldState.getOrDefault(emp.getId(), Map.of()).get(d);
                String newName = newState.getOrDefault(emp.getId(), Map.of()).get(d);
                if (oldName == null ? newName != null : !oldName.equals(newName)) {
                    changes.add(new SaveMonthGridResult.Change(emp.getId(), emp.getName(),
                            AttendanceSupport.deptName(deptNames, emp.getDeptId()),
                            d.toString(), oldName, newName));
                }
            }
        }
        return changes;
    }

    static ScheduleView toView(ScheduleEntity s) {
        return new ScheduleView(s.getId(), s.getEmployeeId(), s.getWorkDate(), s.getShiftId(),
                s.getShiftName(), s.getStartTime(), s.getEndTime(), s.getScheduledHours());
    }

    private static AttendanceException badRequest(String message) {
        return new AttendanceException(400, message);
    }
}
