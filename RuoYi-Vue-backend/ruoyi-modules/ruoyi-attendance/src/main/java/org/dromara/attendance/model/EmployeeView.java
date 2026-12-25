package org.dromara.attendance.model;

import java.time.LocalDate;

/**
 * 员工扩展档案视图（deptName/groupName 为展示冗余，分别读 IAM 部门与考勤组）。
 */
public record EmployeeView(
        Long id,
        Long userId,
        String name,
        Long deptId,
        String deptName,
        String dingtalkUserid,
        String dingtalkUnionid,
        String mobile,
        LocalDate hireDate,
        Long groupId,
        String groupName,
        Integer sortOrder,
        String status
) {
}
