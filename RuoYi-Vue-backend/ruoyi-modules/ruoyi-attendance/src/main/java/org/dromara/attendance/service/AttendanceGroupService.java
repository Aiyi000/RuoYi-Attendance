package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.AttendanceGroupEntity;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.OvertimePolicyEntity;
import org.dromara.attendance.mapper.AttendanceGroupMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.OvertimePolicyMapper;
import org.dromara.attendance.model.DepartmentOptionView;
import org.dromara.attendance.model.GroupOptionView;
import org.dromara.attendance.model.GroupView;
import org.dromara.attendance.model.SaveGroupCommand;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 自定义考勤组服务（逻辑移植自原考勤系统 AttendanceGroupController）。
 *
 * <p>一人只在一个考勤组（员工扩展表 groupId 单值）：选进新组即自动从原组移出，
 * 移出组变为未分组。整部门建组是快照（前端把部门成员 id 传入），跨部门挑人同样支持。
 * 权限口径对齐原系统：增改由 attendance:group:write 把关（超级管理员+人事），
 * 删除由 attendance:group:delete 把关（仅超级管理员，成员变未分组、加班策略连带删除）；
 * 列表部门负责人只看含可见成员的组且成员只列可见范围，空组仅超级管理员/人事可见。
 * 原系统「员工身上有 groupId 但组未建档」的合并逻辑在平台不再需要：
 * groupId 是考勤组主键，钉钉同步（阶段 2d）建组时直接建档。</p>
 */
@Service
public class AttendanceGroupService {

    private final AttendanceGroupMapper groupMapper;
    private final EmployeeMapper employeeMapper;
    private final OvertimePolicyMapper policyMapper;
    private final IamDirectoryMapper iamDirectoryMapper;
    private final AttendanceScopeService scope;

    public AttendanceGroupService(AttendanceGroupMapper groupMapper, EmployeeMapper employeeMapper,
                                  OvertimePolicyMapper policyMapper, IamDirectoryMapper iamDirectoryMapper,
                                  AttendanceScopeService scope) {
        this.groupMapper = groupMapper;
        this.employeeMapper = employeeMapper;
        this.policyMapper = policyMapper;
        this.iamDirectoryMapper = iamDirectoryMapper;
        this.scope = scope;
    }

    /** 考勤组列表（含可见成员与加班策略模式）。 */
    public List<GroupView> list() {
        Map<Long, List<EmployeeEntity>> members = new LinkedHashMap<>();
        for (EmployeeEntity e : scope.filterEmployees(employeeMapper.selectList(null))) {
            if (e.getGroupId() != null) {
                members.computeIfAbsent(e.getGroupId(), k -> new ArrayList<>()).add(e);
            }
        }
        Map<Long, String> deptNames = iamDirectoryMapper.listDepartments().stream()
                .collect(Collectors.toMap(DepartmentOptionView::id, DepartmentOptionView::deptName));
        List<GroupView> out = new ArrayList<>();
        for (AttendanceGroupEntity group : groupMapper.selectList(
                new LambdaQueryWrapper<AttendanceGroupEntity>().orderByAsc(AttendanceGroupEntity::getId))) {
            List<EmployeeEntity> visible = members.getOrDefault(group.getId(), List.of());
            // 空组（无可见成员）只有超级管理员/人事可见，否则部门负责人会看到其他部门的组
            if (visible.isEmpty() && !scope.isAdminOrHr()) {
                continue;
            }
            List<GroupView.MemberView> memberViews = visible.stream()
                    .map(e -> new GroupView.MemberView(e.getId(), e.getName(), e.getDeptId(),
                            e.getDeptId() == null ? "" : deptNames.getOrDefault(e.getDeptId(), "")))
                    .toList();
            out.add(new GroupView(group.getId(), group.getName(), group.getDeptId(),
                    memberViews.size(), memberViews, convertModeOf(group.getId())));
        }
        return out;
    }

    /**
     * 考勤组下拉选项（排班/月报用，原 /employees/groups 语义）：
     * 按可见员工计数，含「未分组」（groupId=null）；空组仅超级管理员/人事可见。
     */
    public List<GroupOptionView> options() {
        Map<Long, Long> counts = new LinkedHashMap<>();
        for (EmployeeEntity e : scope.filterEmployees(employeeMapper.selectList(null))) {
            counts.merge(e.getGroupId(), 1L, Long::sum);
        }
        Map<Long, String> names = groupMapper.selectList(null).stream()
                .collect(Collectors.toMap(AttendanceGroupEntity::getId, AttendanceGroupEntity::getName));
        if (scope.isAdminOrHr()) {
            for (Long groupId : names.keySet()) {
                counts.putIfAbsent(groupId, 0L);
            }
        }
        List<GroupOptionView> out = new ArrayList<>();
        for (Map.Entry<Long, Long> entry : counts.entrySet()) {
            String name = entry.getKey() == null ? "未分组" : names.getOrDefault(entry.getKey(), "考勤组" + entry.getKey());
            out.add(new GroupOptionView(entry.getKey(), name, entry.getValue()));
        }
        out.sort(Comparator.comparing(GroupOptionView::groupId,
                Comparator.nullsLast(Long::compareTo)));
        return out;
    }

    /** 新建考勤组：成员从原组自动移出。 */
    @Transactional
    public GroupView create(SaveGroupCommand cmd) {
        requireUniqueName(cmd.name().trim(), null);
        AttendanceGroupEntity group = new AttendanceGroupEntity();
        group.setName(cmd.name().trim());
        group.setDeptId(cmd.deptId());
        groupMapper.insert(group);
        assignMembers(group.getId(), memberIds(cmd));
        return viewOf(group);
    }

    /** 改名 + 全量替换成员：被移出的人变为未分组。 */
    @Transactional
    public GroupView update(Long groupId, SaveGroupCommand cmd) {
        AttendanceGroupEntity group = requireGroup(groupId);
        requireUniqueName(cmd.name().trim(), groupId);
        group.setName(cmd.name().trim());
        if (cmd.deptId() != null) {
            group.setDeptId(cmd.deptId());
        }
        groupMapper.updateById(group);
        Set<Long> wanted = new LinkedHashSet<>(memberIds(cmd));
        for (EmployeeEntity e : employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getGroupId, groupId))) {
            if (!wanted.contains(e.getId())) {
                clearGroup(e.getId());
            }
        }
        assignMembers(groupId, new ArrayList<>(wanted));
        return viewOf(groupMapper.selectById(groupId));
    }

    /** 删除考勤组：成员变为未分组，该组加班策略一并删除。返回清出人数。 */
    @Transactional
    public int delete(Long groupId) {
        requireGroup(groupId);
        int cleared = employeeMapper.update(null, new LambdaUpdateWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getGroupId, groupId)
                .set(EmployeeEntity::getGroupId, null));
        policyMapper.delete(new LambdaQueryWrapper<OvertimePolicyEntity>()
                .eq(OvertimePolicyEntity::getGroupId, groupId));
        groupMapper.deleteById(groupId);
        return cleared;
    }

    private GroupView viewOf(AttendanceGroupEntity group) {
        return list().stream().filter(v -> v.groupId().equals(group.getId())).findFirst()
                .orElse(new GroupView(group.getId(), group.getName(), group.getDeptId(),
                        0, List.of(), convertModeOf(group.getId())));
    }

    private String convertModeOf(Long groupId) {
        OvertimePolicyEntity policy = policyMapper.selectOne(
                new LambdaQueryWrapper<OvertimePolicyEntity>()
                        .eq(OvertimePolicyEntity::getGroupId, groupId).last("LIMIT 1"));
        return policy == null || policy.getConvertMode() == null ? "MANUAL" : policy.getConvertMode();
    }

    private AttendanceGroupEntity requireGroup(Long groupId) {
        AttendanceGroupEntity group = groupId == null ? null : groupMapper.selectById(groupId);
        if (group == null) {
            throw new AttendanceException(400, "考勤组不存在：id=" + groupId);
        }
        return group;
    }

    private void requireUniqueName(String name, Long excludeGroupId) {
        AttendanceGroupEntity exist = groupMapper.selectOne(
                new LambdaQueryWrapper<AttendanceGroupEntity>()
                        .eq(AttendanceGroupEntity::getName, name).last("LIMIT 1"));
        if (exist != null && !exist.getId().equals(excludeGroupId)) {
            throw new AttendanceException(400, "已有同名考勤组：" + name);
        }
    }

    private List<Long> memberIds(SaveGroupCommand cmd) {
        if (cmd.memberIds() == null) {
            return List.of();
        }
        return cmd.memberIds().stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    /** 把所选员工划入该组（自动从原组移出）；返回实际划入人数。 */
    private int assignMembers(Long groupId, List<Long> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        List<EmployeeEntity> employees = employeeMapper.selectBatchIds(ids);
        if (employees.size() != new LinkedHashSet<>(ids).size()) {
            throw new AttendanceException(400, "所选员工中有不存在的记录，请刷新后重试");
        }
        for (EmployeeEntity e : employees) {
            if (!groupId.equals(e.getGroupId())) {
                employeeMapper.update(null, new LambdaUpdateWrapper<EmployeeEntity>()
                        .eq(EmployeeEntity::getId, e.getId())
                        .set(EmployeeEntity::getGroupId, groupId));
            }
        }
        return employees.size();
    }

    private void clearGroup(Long employeeId) {
        employeeMapper.update(null, new LambdaUpdateWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getId, employeeId)
                .set(EmployeeEntity::getGroupId, null));
    }
}
