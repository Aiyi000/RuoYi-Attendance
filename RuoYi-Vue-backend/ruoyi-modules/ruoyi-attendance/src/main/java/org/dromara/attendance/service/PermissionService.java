package org.dromara.attendance.service;

import org.dromara.system.api.model.LoginUser;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.Role;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.UserMapper;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 权限判定（移植代码口径，平台 RBAC 适配）：原 PermissionService 的 API 与文案保留，
 * 底层判定走 {@link AttendanceScopeService}（角色映射与数据范围同 2a/2b 口径：
 * 负责人范围含下级部门，普通员工仅本人）。
 */
@Service
public class PermissionService {

    private final AttendanceScopeService scope;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final IamDirectoryMapper iam;

    public PermissionService(AttendanceScopeService scope, EmployeeMapper employeeMapper,
                             UserMapper userMapper, IamDirectoryMapper iam) {
        this.scope = scope;
        this.employeeMapper = employeeMapper;
        this.userMapper = userMapper;
        this.iam = iam;
    }

    /** 当前登录用户（原四角色映射口径）。 */
    public CurrentUser me() {
        LoginUser subject = scope.me();
        Role role = scope.isSuperAdmin() ? Role.ADMIN
                : scope.isHr() ? Role.HR
                : scope.isDeptManager() ? Role.DEPT_MANAGER
                : Role.EMPLOYEE;
        String deptName = subject.getDeptId() == null ? null : iam.deptNameById(subject.getDeptId());
        return new CurrentUser(subject.getUserId(), subject.getUsername(), subject.getNickname(),
                role, deptName, subject.getDeptId(), scope.selfEmployeeId());
    }

    public User meUser() {
        return userMapper.selectById(scope.me().getUserId());
    }

    public void requireAdmin() {
        if (!scope.isSuperAdmin()) {
            throw new ForbiddenException("仅管理员可执行此操作");
        }
    }

    public void requireAdminOrHr() {
        if (!scope.isAdminOrHr()) {
            throw new ForbiddenException("仅管理员与人事可查看");
        }
    }

    public void requireAdminHrOrDeptManager() {
        if (!scope.isAdminOrHr() && !scope.isDeptManager()) {
            throw new ForbiddenException("仅管理员、人事与部门负责人可查看");
        }
    }

    /**
     * 部门范围（原口径：仅部门负责人返回部门名，其余 null）。
     * 平台部门是树，负责人范围含下级——按名过滤的旧调用点请优先用
     * {@link AttendanceScopeService#deptScopeIds()}；本方法保留给按部门名快照过滤的兼容路径，
     * 返回本人部门名（无部门返回空串，匹配不到任何部门，宁可收紧）。
     */
    public String deptScope() {
        if (!scope.isDeptManager() || scope.isAdminOrHr()) {
            return null;
        }
        String deptName = me().department();
        return deptName == null ? "" : deptName;
    }

    public Long selfEmployeeId() {
        return scope.selfEmployeeId();
    }

    public boolean inScope(EmployeeEntity employee) {
        return scope.inScope(employee);
    }

    public void requireEmployeeInScope(Long employeeId) {
        scope.requireEmployeeInScope(employeeId);
    }

    public void requireEmployeesInScope(Collection<Long> employeeIds) {
        scope.requireEmployeesInScope(employeeIds);
    }

    /** 可见员工 id 集合：全部可见返回 null（原口径）。 */
    public Set<Long> scopedEmployeeIds() {
        return scope.scopedEmployeeIds();
    }

    public List<EmployeeEntity> filterEmployees(List<EmployeeEntity> all) {
        return scope.filterEmployees(all);
    }

    /** 全部员工档案（余额列表等全量遍历用，范围过滤由调用方做）。 */
    public List<EmployeeEntity> allEmployees() {
        return employeeMapper.selectList(null);
    }
}
