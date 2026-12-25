package org.dromara.attendance.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * 员工扩展档案保存命令（新建时 id 为空）。
 *
 * <p>userId 可空（普通员工未建平台账号）；deptId 为 IAM 部门 id；
 * groupId 一般由考勤组管理维护，这里传入时同样生效（一人一组）。</p>
 */
public record SaveEmployeeCommand(
        Long id,

        Long userId,

        @NotBlank(message = "员工姓名不能为空")
        @Size(max = 64, message = "员工姓名过长")
        String name,

        Long deptId,

        @Size(max = 64, message = "钉钉 userid 过长")
        String dingtalkUserid,

        @Size(max = 64, message = "钉钉 unionid 过长")
        String dingtalkUnionid,

        @Size(max = 32, message = "手机号过长")
        String mobile,

        LocalDate hireDate,

        Long groupId,

        Integer sortOrder,

        String status
) {
}
