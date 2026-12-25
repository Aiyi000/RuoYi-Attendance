package org.dromara.attendance.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;

/**
 * 班次保存命令（新建时 id 为空）。
 *
 * <p>segments 非空时为多段班次（起止时间取首段上班、末段下班）；
 * 为空时用 startTime/endTime 单段。workHours/overnight 由服务端计算，不在命令里。
 * departmentIds 为适用部门（IAM 部门 id），allDepartments=true 时忽略。</p>
 */
public record SaveShiftCommand(
        Long id,

        @NotBlank(message = "班次名称不能为空")
        @Size(max = 64, message = "班次名称过长")
        String name,

        @NotBlank(message = "班次编码不能为空")
        @Size(max = 32, message = "班次编码过长")
        String code,

        LocalTime startTime,

        LocalTime endTime,

        Integer restMinutes,

        @Size(max = 16, message = "颜色值过长")
        String color,

        Boolean enabled,

        Boolean allDepartments,

        List<Long> departmentIds,

        @Valid
        List<SegmentCommand> segments,

        @Size(max = 512, message = "备注过长")
        String remark
) {

    /** 一段工作时间（顺序即段序，跨夜段只能是最后一段）。 */
    public record SegmentCommand(LocalTime startTime, LocalTime endTime) {
    }
}
