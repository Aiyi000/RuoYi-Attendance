package org.dromara.attendance.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 考勤组保存命令：新建传 name+memberIds；编辑为改名 + 全量替换成员
 * （被移出的人变为未分组，选进的人自动从原组移出）。deptId 仅记建组来源部门。
 */
public record SaveGroupCommand(
        @NotBlank(message = "考勤组名称不能为空")
        @Size(max = 128, message = "考勤组名称过长")
        String name,

        Long deptId,

        List<Long> memberIds
) {
}
