package org.dromara.attendance.domain;

/**
 * 原考勤系统四角色（移植代码内部口径）。与平台角色映射：
 * ADMIN&lt;-&gt;SUPER_ADMIN、HR&lt;-&gt;HR、DEPT_MANAGER&lt;-&gt;DEPT_MANAGER、EMPLOYEE&lt;-&gt;STAFF_MEMBER。
 */
public enum Role {
    ADMIN("管理员"),
    HR("人事"),
    DEPT_MANAGER("部门负责人"),
    EMPLOYEE("普通员工");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
