package org.dromara.attendance.mapper;

import org.dromara.attendance.domain.Role;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.model.DirectoryUserRow;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 账号目录只读适配（移植代码沿用原 UserMapper API）：底层读平台 IAM
 * （sys_user/role/department + 考勤员工档案关联），绝不写入。
 * 角色映射：SUPER_ADMIN-&gt;ADMIN、HR-&gt;HR、DEPT_MANAGER-&gt;DEPT_MANAGER、
 * STAFF_MEMBER/无角色-&gt;EMPLOYEE；多角色按此优先级取最高（与数据范围最宽口径一致）。
 * department 为部门名（审批单快照口径），enabled = 账号 status=ACTIVE。
 */
@Component
public class UserMapper {

    private final IamDirectoryMapper iam;

    public UserMapper(IamDirectoryMapper iam) {
        this.iam = iam;
    }

    public User selectById(Long id) {
        return id == null ? null : toUser(iam.findUserById(id));
    }

    public Optional<User> findByUsername(String username) {
        return Optional.ofNullable(toUser(iam.findUserByUsername(username)));
    }

    public Optional<User> findByEmployeeId(Long employeeId) {
        List<DirectoryUserRow> rows = iam.findUsersByEmployeeId(employeeId);
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(toUser(rows.get(0)));
    }

    /** 按关联员工档案查账号（无则 null，移植代码 selectOne 语义）。 */
    public User findOneByEmployeeId(Long employeeId) {
        return findByEmployeeId(employeeId).orElse(null);
    }

    public List<User> findByRole(Role role) {
        return iam.findUsersByRoleCode(platformRoleCode(role)).stream().map(UserMapper::toUser).toList();
    }

    public List<User> findByRoleAndDepartment(Role role, String department) {
        return findByRole(role).stream()
                .filter(u -> department != null && department.equals(u.getDepartment()))
                .toList();
    }

    /** 指定部门名下全部账号（原 selectList eq department 语义）。 */
    public List<User> findByDepartment(String department) {
        return iam.findUsersByDeptName(department).stream().map(UserMapper::toUser).toList();
    }

    /** 全部启用账号。 */
    public List<User> findEnabled() {
        return iam.findEnabledUsers().stream().map(UserMapper::toUser).toList();
    }

    static String platformRoleCode(Role role) {
        return switch (role) {
            case ADMIN -> "superadmin";
            case HR -> "hr";
            case DEPT_MANAGER -> "dept_manager";
            case EMPLOYEE -> "employee";
        };
    }

    static User toUser(DirectoryUserRow row) {
        if (row == null) {
            return null;
        }
        User user = new User();
        user.setId(row.id());
        user.setUsername(row.username());
        user.setDisplayName(row.displayName());
        user.setDepartment(row.deptName());
        user.setDepartmentId(row.departmentId());
        user.setEmployeeId(row.employeeId());
        user.setEnabled("0".equals(row.status()));
        user.setRole(roleOf(row));
        return user;
    }

    private static Role roleOf(DirectoryUserRow row) {
        if (Integer.valueOf(1).equals(row.superAdmin())) {
            return Role.ADMIN;
        }
        if (Integer.valueOf(1).equals(row.hr())) {
            return Role.HR;
        }
        if (Integer.valueOf(1).equals(row.deptManager())) {
            return Role.DEPT_MANAGER;
        }
        return Role.EMPLOYEE;
    }
}
