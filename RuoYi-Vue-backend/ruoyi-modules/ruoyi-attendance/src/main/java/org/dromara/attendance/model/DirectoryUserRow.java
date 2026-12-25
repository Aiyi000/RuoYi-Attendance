package org.dromara.attendance.model;

/**
 * IAM 账号目录行（IamDirectoryMapper 只读查询结果）：账号 + 部门名 + 四角色标记
 * + 关联考勤员工档案 id。角色标记用 EXISTS 子查询（双库可移植，不用 GROUP_CONCAT）。
 */
public record DirectoryUserRow(Long id, String username, String displayName,
                               Long departmentId, String deptName, String status,
                               Long employeeId, Integer superAdmin, Integer hr,
                               Integer deptManager, Integer staff) {
}
