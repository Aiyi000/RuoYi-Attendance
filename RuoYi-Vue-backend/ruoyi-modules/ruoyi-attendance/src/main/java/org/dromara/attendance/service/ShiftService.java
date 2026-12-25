package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.ShiftDepartmentEntity;
import org.dromara.attendance.domain.ShiftEntity;
import org.dromara.attendance.domain.ShiftSegmentEntity;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.ShiftDepartmentMapper;
import org.dromara.attendance.domain.ScheduleEntity;
import org.dromara.attendance.mapper.ScheduleMapper;
import org.dromara.attendance.mapper.ShiftMapper;
import org.dromara.attendance.mapper.ShiftSegmentMapper;
import org.dromara.attendance.model.SaveShiftCommand;
import org.dromara.attendance.model.ShiftView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 班次服务：CRUD + 工时/跨夜计算 + 适用部门（逻辑移植自原考勤系统 ShiftService）。
 *
 * <p>多段班次的段存 att_shift_segment 子表、适用部门存 att_shift_dept
 * （IAM 部门 id，原系统存部门名），均由本服务显式读写。
 * 权限口径对齐原系统：列表部门负责人只看本部门（含下级）可用班次，超级管理员/人事/普通员工看全部；
 * 新建/编辑/删除由 Controller 的 attendance:shift:write 把关（超级管理员+人事，
 * 原系统人事可删班次，故删除不单独设权限码）。</p>
 */
@Service
public class ShiftService {

    private final ShiftMapper shiftMapper;
    private final ShiftSegmentMapper segmentMapper;
    private final ShiftDepartmentMapper shiftDeptMapper;
    private final IamDirectoryMapper iamDirectoryMapper;
    private final ScheduleMapper scheduleMapper;
    private final AttendanceScopeService scope;

    public ShiftService(ShiftMapper shiftMapper, ShiftSegmentMapper segmentMapper,
                        ShiftDepartmentMapper shiftDeptMapper, IamDirectoryMapper iamDirectoryMapper,
                        ScheduleMapper scheduleMapper, AttendanceScopeService scope) {
        this.shiftMapper = shiftMapper;
        this.segmentMapper = segmentMapper;
        this.shiftDeptMapper = shiftDeptMapper;
        this.iamDirectoryMapper = iamDirectoryMapper;
        this.scheduleMapper = scheduleMapper;
        this.scope = scope;
    }

    /** 是否跨夜：下班时间小于等于上班时间，视为次日下班。 */
    public static boolean isOvernight(LocalTime start, LocalTime end) {
        return !end.isAfter(start);
    }

    /** 工作小时数：时段时长（跨夜加 24 小时）减休息分钟，四舍五入 2 位小数。 */
    public static double calcWorkHours(LocalTime start, LocalTime end, int restMinutes) {
        long seconds = end.toSecondOfDay() - start.toSecondOfDay();
        if (seconds <= 0) {
            seconds += 24L * 3600;
        }
        long minutes = seconds / 60 - Math.max(0, restMinutes);
        if (minutes < 0) {
            minutes = 0;
        }
        return round2(minutes / 60.0);
    }

    /**
     * 多段班次工作小时数：各段时长之和减休息分钟。
     * 段间间隔（如午休）本身不计入各段时长，不再重复扣；restMinutes 按整个班次扣一次。
     */
    public static double calcWorkHours(List<SaveShiftCommand.SegmentCommand> segments, int restMinutes) {
        long minutes = 0;
        for (SaveShiftCommand.SegmentCommand s : segments) {
            long seconds = s.endTime().toSecondOfDay() - s.startTime().toSecondOfDay();
            if (seconds <= 0) {
                seconds += 24L * 3600;
            }
            minutes += seconds / 60;
        }
        minutes -= Math.max(0, restMinutes);
        if (minutes < 0) {
            minutes = 0;
        }
        return round2(minutes / 60.0);
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** 班次列表：部门负责人只看可见部门可用的班次，其余角色看全部。 */
    public List<ShiftView> list() {
        List<ShiftEntity> all = shiftMapper.selectList(
                new LambdaQueryWrapper<ShiftEntity>().orderByAsc(ShiftEntity::getId));
        if (scope.isDeptManager() && !scope.isAllVisible()) {
            Set<Long> deptIds = scope.deptScopeIds();
            all = all.stream().filter(s -> isAssignedToAnyDept(s, deptIds)).toList();
        }
        return all.stream().map(this::toView).toList();
    }

    /**
     * 已启用班次：可按部门过滤；部门负责人只能查可见部门，
     * 不传部门时部门负责人按可见部门过滤、其余角色看全部已启用。
     */
    public List<ShiftView> listEnabled(Long deptId) {
        List<ShiftEntity> enabled = shiftMapper.selectList(new LambdaQueryWrapper<ShiftEntity>()
                .eq(ShiftEntity::getEnabled, true).orderByAsc(ShiftEntity::getId));
        if (deptId != null) {
            if (!scope.inScopeDept(deptId)) {
                throw new AttendanceException(403, "无权查看其他部门的班次");
            }
            return enabled.stream().filter(s -> isAssignedToDept(s, deptId)).map(this::toView).toList();
        }
        if (scope.isDeptManager() && !scope.isAllVisible()) {
            Set<Long> deptIds = scope.deptScopeIds();
            enabled = enabled.stream().filter(s -> isAssignedToAnyDept(s, deptIds)).toList();
        }
        return enabled.stream().map(this::toView).toList();
    }

    /** 班次详情（部门负责人只能看可见部门可用且已启用的班次，原系统同口径）。 */
    public ShiftView get(Long id) {
        ShiftEntity shift = requireShift(id);
        if (scope.isDeptManager() && !scope.isAllVisible()
                && !(Boolean.TRUE.equals(shift.getEnabled())
                && isAssignedToAnyDept(shift, scope.deptScopeIds()))) {
            throw new AttendanceException(403, "该班次不适用于您管理的部门");
        }
        return toView(shift);
    }

    /** 查班次实体（不存在抛错；供后续排班/核对阶段复用）。 */
    public ShiftEntity requireShift(Long id) {
        ShiftEntity shift = id == null ? null : shiftMapper.selectById(id);
        if (shift == null) {
            throw new AttendanceException(400, "班次不存在：id=" + id);
        }
        return shift;
    }

    /** 班次的段列表（按段序；无段记录返回空，调用方用起止时间拼单段兜底）。 */
    public List<ShiftSegmentEntity> segmentsOf(Long shiftId) {
        return segmentMapper.selectList(new LambdaQueryWrapper<ShiftSegmentEntity>()
                .eq(ShiftSegmentEntity::getShiftId, shiftId)
                .orderByAsc(ShiftSegmentEntity::getSeq));
    }

    /** 某部门可用该班次（已启用且全部部门可用，或明确分配给了该部门）。 */
    public boolean isAvailableForDept(ShiftEntity shift, Long deptId) {
        return shift != null && Boolean.TRUE.equals(shift.getEnabled()) && isAssignedToDept(shift, deptId);
    }

    /** 班次是否分配给了该部门（不看启用状态）。 */
    public boolean isAssignedToDept(ShiftEntity shift, Long deptId) {
        if (shift == null) {
            return false;
        }
        if (Boolean.TRUE.equals(shift.getAllDepartments())) {
            return true;
        }
        if (deptId == null) {
            return false;
        }
        return shiftDeptMapper.selectCount(new LambdaQueryWrapper<ShiftDepartmentEntity>()
                .eq(ShiftDepartmentEntity::getShiftId, shift.getId())
                .eq(ShiftDepartmentEntity::getDeptId, deptId)) > 0;
    }

    private boolean isAssignedToAnyDept(ShiftEntity shift, Set<Long> deptIds) {
        if (Boolean.TRUE.equals(shift.getAllDepartments())) {
            return true;
        }
        if (deptIds == null || deptIds.isEmpty()) {
            return false;
        }
        return shiftDeptMapper.selectCount(new LambdaQueryWrapper<ShiftDepartmentEntity>()
                .eq(ShiftDepartmentEntity::getShiftId, shift.getId())
                .in(ShiftDepartmentEntity::getDeptId, deptIds)) > 0;
    }

    /** 保存班次：校验段与适用部门、服务端算工时/跨夜、段与适用部门全量替换。 */
    @Transactional
    public ShiftView save(SaveShiftCommand cmd) {
        int restMinutes = cmd.restMinutes() == null ? 0 : cmd.restMinutes();
        List<SaveShiftCommand.SegmentCommand> segments =
                cmd.segments() == null ? List.of() : cmd.segments();
        LocalTime startTime;
        LocalTime endTime;
        double workHours;
        if (!segments.isEmpty()) {
            if (segments.size() > 6) {
                throw badRequest("一个班次最多 6 段");
            }
            LocalTime prevEnd = null;
            for (int i = 0; i < segments.size(); i++) {
                SaveShiftCommand.SegmentCommand s = segments.get(i);
                if (s.startTime() == null || s.endTime() == null) {
                    throw badRequest("每段的上班/下班时间都不能为空");
                }
                if (s.startTime().equals(s.endTime())) {
                    throw badRequest("每段的上班时间不能等于下班时间");
                }
                boolean overnightSeg = isOvernight(s.startTime(), s.endTime());
                if (overnightSeg && i != segments.size() - 1) {
                    throw badRequest("跨夜段只能是最后一段");
                }
                if (prevEnd != null && !overnightSeg && s.startTime().isBefore(prevEnd)) {
                    throw badRequest("各段时间不能重叠");
                }
                if (!overnightSeg) {
                    prevEnd = s.endTime();
                }
            }
            startTime = segments.get(0).startTime();
            endTime = segments.get(segments.size() - 1).endTime();
            workHours = calcWorkHours(segments, restMinutes);
        } else {
            if (cmd.startTime() == null || cmd.endTime() == null) {
                throw badRequest("班次的上班/下班时间不能为空");
            }
            if (cmd.startTime().equals(cmd.endTime()) && restMinutes >= 24 * 60) {
                throw badRequest("休息时间不能超过班次时长");
            }
            startTime = cmd.startTime();
            endTime = cmd.endTime();
            workHours = calcWorkHours(startTime, endTime, restMinutes);
        }
        ShiftEntity exist = shiftMapper.selectOne(new LambdaQueryWrapper<ShiftEntity>()
                .eq(ShiftEntity::getCode, cmd.code().trim()).last("LIMIT 1"));
        if (exist != null && !exist.getId().equals(cmd.id())) {
            throw badRequest("班次编码 " + cmd.code().trim() + " 已存在");
        }
        boolean allDepartments = cmd.allDepartments() == null || cmd.allDepartments();
        List<Long> departmentIds = new ArrayList<>();
        if (!allDepartments) {
            if (cmd.departmentIds() != null) {
                departmentIds.addAll(new LinkedHashSet<>(cmd.departmentIds()));
                departmentIds.removeIf(java.util.Objects::isNull);
            }
            if (departmentIds.isEmpty()) {
                throw badRequest("未勾选“全部部门”时请至少选择一个适用部门");
            }
            for (Long deptId : departmentIds) {
                if (iamDirectoryMapper.countActiveDepartment(deptId) == 0) {
                    throw badRequest("适用部门不存在或已停用：id=" + deptId);
                }
            }
        }

        ShiftEntity shift = cmd.id() == null ? new ShiftEntity() : requireShift(cmd.id());
        shift.setName(cmd.name().trim());
        shift.setCode(cmd.code().trim());
        shift.setStartTime(startTime);
        shift.setEndTime(endTime);
        shift.setWorkHours(workHours);
        shift.setOvernight(isOvernight(startTime, endTime));
        shift.setRestMinutes(restMinutes);
        shift.setColor(cmd.color() == null || cmd.color().isBlank() ? "#2563eb" : cmd.color().trim());
        shift.setEnabled(cmd.enabled() == null || cmd.enabled());
        shift.setAllDepartments(allDepartments);
        shift.setRemark(cmd.remark());
        if (shift.getId() == null) {
            shiftMapper.insert(shift);
        } else {
            shiftMapper.updateById(shift);
        }
        // 段与适用部门全量替换（逻辑删除旧行后插入新行）
        segmentMapper.delete(new LambdaQueryWrapper<ShiftSegmentEntity>()
                .eq(ShiftSegmentEntity::getShiftId, shift.getId()));
        for (int i = 0; i < segments.size(); i++) {
            ShiftSegmentEntity segment = new ShiftSegmentEntity();
            segment.setShiftId(shift.getId());
            segment.setSeq(i);
            segment.setStartTime(segments.get(i).startTime());
            segment.setEndTime(segments.get(i).endTime());
            segmentMapper.insert(segment);
        }
        shiftDeptMapper.delete(new LambdaQueryWrapper<ShiftDepartmentEntity>()
                .eq(ShiftDepartmentEntity::getShiftId, shift.getId()));
        for (Long deptId : departmentIds) {
            ShiftDepartmentEntity rel = new ShiftDepartmentEntity();
            rel.setShiftId(shift.getId());
            rel.setDeptId(deptId);
            shiftDeptMapper.insert(rel);
        }
        return toView(shiftMapper.selectById(shift.getId()));
    }

    /**
     * 删除班次（连带段与适用部门）：仍有排班引用时拒绝删除（原系统口径，阶段 2b 补齐）。
     */
    @Transactional
    public void delete(Long id) {
        requireShift(id);
        long referenced = scheduleMapper.selectCount(new LambdaQueryWrapper<ScheduleEntity>()
                .eq(ScheduleEntity::getShiftId, id));
        if (referenced > 0) {
            throw badRequest("该班次已有排班在使用，不能删除；可以先停用，或把相关排班改成其他班次。");
        }
        segmentMapper.delete(new LambdaQueryWrapper<ShiftSegmentEntity>()
                .eq(ShiftSegmentEntity::getShiftId, id));
        shiftDeptMapper.delete(new LambdaQueryWrapper<ShiftDepartmentEntity>()
                .eq(ShiftDepartmentEntity::getShiftId, id));
        shiftMapper.deleteById(id);
    }

    private ShiftView toView(ShiftEntity shift) {
        List<ShiftView.SegmentView> segments = segmentsOf(shift.getId()).stream()
                .map(s -> new ShiftView.SegmentView(s.getSeq(), s.getStartTime(), s.getEndTime()))
                .toList();
        List<Long> departmentIds = Boolean.TRUE.equals(shift.getAllDepartments())
                ? List.of()
                : shiftDeptMapper.selectList(new LambdaQueryWrapper<ShiftDepartmentEntity>()
                        .eq(ShiftDepartmentEntity::getShiftId, shift.getId()))
                        .stream().map(ShiftDepartmentEntity::getDeptId).toList();
        return new ShiftView(shift.getId(), shift.getName(), shift.getCode(),
                shift.getStartTime(), shift.getEndTime(), shift.getWorkHours(), shift.getOvernight(),
                shift.getRestMinutes(), shift.getColor(), shift.getEnabled(), shift.getAllDepartments(),
                departmentIds, segments, shift.getRemark());
    }

    private static AttendanceException badRequest(String message) {
        return new AttendanceException(400, message);
    }
}
