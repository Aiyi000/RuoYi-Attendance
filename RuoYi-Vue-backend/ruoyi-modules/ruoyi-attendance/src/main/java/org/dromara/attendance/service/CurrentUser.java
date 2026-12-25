package org.dromara.attendance.service;

import org.dromara.attendance.domain.Role;

/**
 * 当前登录用户（移植代码口径）：平台 AuthSubject 映射而来。
 * role 为原四角色映射值；department 为部门名快照口径，departmentId 为 IAM 部门 id；
 * employeeId 为关联的考勤员工档案 id（未关联为空）。
 */
public record CurrentUser(Long userId, String username, String displayName,
                          Role role, String department, Long departmentId, Long employeeId) {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public boolean isHr() {
        return role == Role.HR;
    }

    public boolean isDeptManager() {
        return role == Role.DEPT_MANAGER;
    }

    public boolean isEmployee() {
        return role == Role.EMPLOYEE;
    }

    /** 是否可写业务数据：只有管理员与部门负责人（人事只读口径，原系统同）。 */
    public boolean canWrite() {
        return role == Role.ADMIN || role == Role.DEPT_MANAGER;
    }
}
