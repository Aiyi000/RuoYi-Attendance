package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.AttendanceGroupEntity;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.mapper.AttendanceGroupMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.model.DepartmentOptionView;
import org.dromara.attendance.model.EmployeeView;
import org.dromara.attendance.model.SaveEmployeeCommand;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 员工扩展档案服务：列表（数据范围过滤）/详情/增改/部门下拉。
 *
 * <p>部门与账号主数据在平台 IAM，本服务只维护考勤扩展字段；钉钉人员同步阶段 2d 再接
 * （字段已预留）。增改权限由 Controller 的 attendance:employee:write 把关
 * （超级管理员+人事，对齐原系统人员维护口径）；原系统无删除员工接口，
 * 离职用 status=DISABLED 停用，历史排班/报表不受影响。</p>
 */
@Service
public class EmployeeService {

    private static final List<String> STATUSES = List.of("ACTIVE", "DISABLED");

    private final EmployeeMapper employeeMapper;
    private final AttendanceGroupMapper groupMapper;
    private final IamDirectoryMapper iamDirectoryMapper;
    private final AttendanceScopeService scope;

    public EmployeeService(EmployeeMapper employeeMapper, AttendanceGroupMapper groupMapper,
                           IamDirectoryMapper iamDirectoryMapper, AttendanceScopeService scope) {
        this.employeeMapper = employeeMapper;
        this.groupMapper = groupMapper;
        this.iamDirectoryMapper = iamDirectoryMapper;
        this.scope = scope;
    }

    /** 人员列表：按数据范围过滤，按部门、部门内顺序、姓名排序（原系统同口径）。 */
    public List<EmployeeView> list() {
        List<EmployeeEntity> list = new ArrayList<>(
                scope.filterEmployees(employeeMapper.selectList(null)));
        list.sort(Comparator
                .comparing(EmployeeEntity::getDeptId, Comparator.nullsFirst(Long::compareTo))
                .thenComparing(e -> e.getSortOrder() == null ? 0 : e.getSortOrder())
                .thenComparing(EmployeeEntity::getName, Comparator.nullsFirst(String::compareTo)));
        return toViews(list);
    }

    /** 员工详情（范围外 403）。 */
    public EmployeeView get(Long id) {
        EmployeeEntity employee = employeeMapper.selectById(id);
        if (employee == null) {
            throw new AttendanceException(400, "员工不存在：id=" + id);
        }
        if (!scope.inScope(employee)) {
            throw new AttendanceException(403, "无权查看其他部门的员工");
        }
        return toViews(List.of(employee)).get(0);
    }

    /** 新建/编辑员工档案（校验部门/账号/考勤组存在，账号与钉钉 userid 不重复关联）。 */
    @Transactional
    public EmployeeView save(SaveEmployeeCommand cmd) {
        String status = cmd.status() == null || cmd.status().isBlank() ? "ACTIVE" : cmd.status().trim();
        if (!STATUSES.contains(status)) {
            throw new AttendanceException(400, "员工状态不合法：" + status);
        }
        if (cmd.deptId() != null && iamDirectoryMapper.countActiveDepartment(cmd.deptId()) == 0) {
            throw new AttendanceException(400, "所属部门不存在或已停用");
        }
        if (cmd.userId() != null && iamDirectoryMapper.countUser(cmd.userId()) == 0) {
            throw new AttendanceException(400, "关联的平台账号不存在");
        }
        if (cmd.groupId() != null && groupMapper.selectById(cmd.groupId()) == null) {
            throw new AttendanceException(400, "所属考勤组不存在");
        }
        requireUnique(cmd.id(), EmployeeEntity::getUserId, cmd.userId(), "该平台账号已关联其他员工档案");
        requireUnique(cmd.id(), EmployeeEntity::getDingtalkUserid, blankToNull(cmd.dingtalkUserid()),
                "该钉钉 userid 已关联其他员工档案");

        EmployeeEntity employee = cmd.id() == null ? new EmployeeEntity() : employeeMapper.selectById(cmd.id());
        if (employee == null) {
            throw new AttendanceException(400, "员工不存在：id=" + cmd.id());
        }
        employee.setUserId(cmd.userId());
        employee.setName(cmd.name().trim());
        employee.setDeptId(cmd.deptId());
        employee.setDingtalkUserid(blankToNull(cmd.dingtalkUserid()));
        employee.setDingtalkUnionid(blankToNull(cmd.dingtalkUnionid()));
        employee.setMobile(blankToNull(cmd.mobile()));
        employee.setHireDate(cmd.hireDate());
        employee.setGroupId(cmd.groupId());
        employee.setSortOrder(cmd.sortOrder() == null ? 0 : cmd.sortOrder());
        employee.setStatus(status);
        if (employee.getId() == null) {
            employeeMapper.insert(employee);
        } else {
            // 全字段回写（含清空字段）：updateById 默认跳过 null，用 update wrapper 显式 set
            employeeMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update
                    .LambdaUpdateWrapper<EmployeeEntity>()
                    .eq(EmployeeEntity::getId, employee.getId())
                    .set(EmployeeEntity::getUserId, employee.getUserId())
                    .set(EmployeeEntity::getName, employee.getName())
                    .set(EmployeeEntity::getDeptId, employee.getDeptId())
                    .set(EmployeeEntity::getDingtalkUserid, employee.getDingtalkUserid())
                    .set(EmployeeEntity::getDingtalkUnionid, employee.getDingtalkUnionid())
                    .set(EmployeeEntity::getMobile, employee.getMobile())
                    .set(EmployeeEntity::getHireDate, employee.getHireDate())
                    .set(EmployeeEntity::getGroupId, employee.getGroupId())
                    .set(EmployeeEntity::getSortOrder, employee.getSortOrder())
                    .set(EmployeeEntity::getStatus, employee.getStatus()));
        }
        return toViews(List.of(employeeMapper.selectById(employee.getId()))).get(0);
    }

    /**
     * 部门下拉（读 IAM 部门树）：全部可见看全部；部门负责人看可见部门；
     * 普通员工只看本人档案所在部门（原系统同口径）。
     */
    public List<DepartmentOptionView> departments() {
        List<DepartmentOptionView> all = iamDirectoryMapper.listDepartments();
        if (scope.isAllVisible()) {
            return all;
        }
        Set<Long> deptIds = scope.deptScopeIds();
        if (!deptIds.isEmpty()) {
            return all.stream().filter(d -> deptIds.contains(d.id())).toList();
        }
        Long selfId = scope.selfEmployeeId();
        if (selfId == null) {
            return List.of();
        }
        EmployeeEntity self = employeeMapper.selectById(selfId);
        if (self == null || self.getDeptId() == null) {
            return List.of();
        }
        return all.stream().filter(d -> d.id().equals(self.getDeptId())).toList();
    }

    private <T> void requireUnique(Long selfId,
                                   com.baomidou.mybatisplus.core.toolkit.support.SFunction<EmployeeEntity, T> column,
                                   T value, String message) {
        if (value == null) {
            return;
        }
        EmployeeEntity exist = employeeMapper.selectOne(new LambdaQueryWrapper<EmployeeEntity>()
                .eq(column, value).last("LIMIT 1"));
        if (exist != null && !exist.getId().equals(selfId)) {
            throw new AttendanceException(400, message);
        }
    }

    private List<EmployeeView> toViews(List<EmployeeEntity> employees) {
        Map<Long, String> deptNames = iamDirectoryMapper.listDepartments().stream()
                .collect(Collectors.toMap(DepartmentOptionView::id, DepartmentOptionView::deptName));
        Map<Long, String> groupNames = groupMapper.selectList(null).stream()
                .collect(Collectors.toMap(AttendanceGroupEntity::getId, AttendanceGroupEntity::getName));
        return employees.stream().map(e -> new EmployeeView(
                e.getId(), e.getUserId(), e.getName(), e.getDeptId(),
                e.getDeptId() == null ? null : deptNames.get(e.getDeptId()),
                e.getDingtalkUserid(), e.getDingtalkUnionid(), e.getMobile(), e.getHireDate(),
                e.getGroupId(), e.getGroupId() == null ? null : groupNames.get(e.getGroupId()),
                e.getSortOrder(), e.getStatus())).toList();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
