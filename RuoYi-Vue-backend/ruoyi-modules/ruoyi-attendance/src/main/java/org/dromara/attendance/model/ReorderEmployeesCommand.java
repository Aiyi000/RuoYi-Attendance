package org.dromara.attendance.model;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * 调整某部门员工排班表行顺序：employeeIds 为该部门员工按新顺序排好的 id 列表，
 * 未列出的该部门员工排到列表之后（保持原相对顺序）。
 */
public record ReorderEmployeesCommand(
        @NotNull Long deptId,
        List<Long> employeeIds
) {
}
