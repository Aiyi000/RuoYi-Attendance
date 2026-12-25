package org.dromara.attendance.domain;

/**
 * 平台 IAM 账号的考勤侧只读投影（移植代码沿用原 User API）。
 * department 为部门名（与审批单 deptName 快照口径一致），departmentId 为 IAM 部门 id；
 * employeeId 为关联的 att_employee.id（未关联为空）；role 为原四角色映射值。
 */
public class User {

    private Long id;
    private String username;
    private String displayName;
    private Role role;
    private String department;
    private Long departmentId;
    private Long employeeId;
    private boolean enabled = true;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public Long getDepartmentId() { return departmentId; }
    public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }
    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public boolean isEnabled() { return enabled; }
    public boolean getEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
