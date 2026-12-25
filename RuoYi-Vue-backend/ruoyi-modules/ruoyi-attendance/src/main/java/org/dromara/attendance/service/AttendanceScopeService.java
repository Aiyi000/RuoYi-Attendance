package org.dromara.attendance.service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.api.model.LoginUser;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 考勤数据范围判定（原考勤系统 PermissionService 范围语义，若依 RBAC 适配）。
 *
 * <p>四角色映射（原 → 若依 role_key）：ADMIN→superadmin、HR→hr、DEPT_MANAGER→dept_manager、
 * EMPLOYEE→employee。部门负责人范围为本部门及下级（sys_dept.ancestors 展开），
 * 普通员工仅本人档案；人事兼任部门负责人也不能改排班（写权限按角色判，排班服务用
 * {@link #isHr()} 单独拦，原规则保留）。</p>
 */
@Service
public class AttendanceScopeService {

    public static final String ROLE_SUPER_ADMIN = "superadmin";
    public static final String ROLE_HR = "hr";
    public static final String ROLE_DEPT_MANAGER = "dept_manager";
    public static final String ROLE_STAFF = "employee";

    private final EmployeeMapper employeeMapper;
    private final IamDirectoryMapper iam;

    public AttendanceScopeService(EmployeeMapper employeeMapper, IamDirectoryMapper iam) {
        this.employeeMapper = employeeMapper;
        this.iam = iam;
    }

    /** 当前登录用户（未登录抛 401）。 */
    public LoginUser me() {
        LoginUser user = LoginHelper.getLoginUser();
        if (user == null) {
            throw new AttendanceException(401, "未登录或登录已过期");
        }
        return user;
    }

    public boolean hasRole(String roleKey) {
        LoginUser user = LoginHelper.getLoginUser();
        if (user != null && user.getRolePermission() != null && user.getRolePermission().contains(roleKey)) {
            return true;
        }
        try {
            return StpUtil.getRoleList().contains(roleKey);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isSuperAdmin() {
        return LoginHelper.isSuperAdmin() || hasRole(ROLE_SUPER_ADMIN);
    }

    public boolean isHr() {
        return hasRole(ROLE_HR);
    }

    /** 超级管理员或人事（原 ADMIN/HR：全部数据可看、维护类可增改）。 */
    public boolean isAdminOrHr() {
        return isSuperAdmin() || isHr();
    }

    public boolean isDeptManager() {
        return hasRole(ROLE_DEPT_MANAGER);
    }

    /** 是否全部数据可见（超级管理员/人事）。 */
    public boolean isAllVisible() {
        return isAdminOrHr();
    }

    /** 是否仅本人可见（普通员工口径）。 */
    public boolean isSelfOnly() {
        return !isAllVisible() && deptScopeIds().isEmpty();
    }

    /**
     * 可见部门 id 集合：全部可见返回 null；部门负责人返回本部门及下级；
     * 普通员工返回空集；负责人无部门返回空集（宁紧勿宽）。
     */
    public Set<Long> deptScopeIds() {
        if (isAllVisible()) {
            return null;
        }
        if (isDeptManager()) {
            Long deptId = me().getDeptId();
            if (deptId == null) {
                return Set.of();
            }
            List<Long> ids = iam.deptAndChildIds(deptId);
            return ids.isEmpty() ? Set.of(deptId) : new HashSet<>(ids);
        }
        return Set.of();
    }

    /** 本人关联的员工档案 id：按 user_id 关联，解析不到返回 null。 */
    public Long selfEmployeeId() {
        EmployeeEntity self = employeeMapper.selectOne(new LambdaQueryWrapper<EmployeeEntity>()
                .eq(EmployeeEntity::getUserId, me().getUserId())
                .last("LIMIT 1"));
        return self == null ? null : self.getId();
    }

    public boolean inScope(EmployeeEntity employee) {
        if (employee == null) {
            return false;
        }
        if (isAllVisible()) {
            return true;
        }
        Set<Long> deptIds = deptScopeIds();
        if (!deptIds.isEmpty()) {
            return employee.getDeptId() != null && deptIds.contains(employee.getDeptId());
        }
        Long selfId = selfEmployeeId();
        return selfId != null && selfId.equals(employee.getId());
    }

    public boolean inScopeDept(Long deptId) {
        if (deptId == null) {
            return isAllVisible();
        }
        if (isAllVisible()) {
            return true;
        }
        Set<Long> deptIds = deptScopeIds();
        if (!deptIds.isEmpty()) {
            return deptIds.contains(deptId);
        }
        Long selfId = selfEmployeeId();
        if (selfId == null) {
            return false;
        }
        EmployeeEntity self = employeeMapper.selectById(selfId);
        return self != null && deptId.equals(self.getDeptId());
    }

    public void requireEmployeeInScope(Long employeeId) {
        EmployeeEntity employee = employeeMapper.selectById(employeeId);
        if (employee == null) {
            throw new AttendanceException(400, "员工不存在：id=" + employeeId);
        }
        if (!inScope(employee)) {
            throw new AttendanceException(403, "无权操作其他部门的员工数据");
        }
    }

    public void requireEmployeesInScope(Collection<Long> employeeIds) {
        for (Long id : employeeIds) {
            requireEmployeeInScope(id);
        }
    }

    /** 可见员工 id 集合：全部可见返回 null。 */
    public Set<Long> scopedEmployeeIds() {
        if (isAllVisible()) {
            return null;
        }
        Set<Long> deptIds = deptScopeIds();
        if (!deptIds.isEmpty()) {
            return employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                            .in(EmployeeEntity::getDeptId, deptIds))
                    .stream().map(EmployeeEntity::getId).collect(Collectors.toSet());
        }
        Long selfId = selfEmployeeId();
        return selfId == null ? Set.of() : Set.of(selfId);
    }

    public List<EmployeeEntity> filterEmployees(List<EmployeeEntity> all) {
        if (isAllVisible()) {
            return all;
        }
        Set<Long> ids = scopedEmployeeIds();
        return all.stream().filter(e -> ids.contains(e.getId())).toList();
    }
}
