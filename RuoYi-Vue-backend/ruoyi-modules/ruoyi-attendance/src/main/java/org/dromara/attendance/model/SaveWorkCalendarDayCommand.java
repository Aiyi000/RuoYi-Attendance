package org.dromara.attendance.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * 工作日历例外日期保存命令（新建 id 为空，编辑带 id）。
 */
public record SaveWorkCalendarDayCommand(
        Long id,

        @NotNull(message = "日期不能为空")
        LocalDate calDate,

        @NotBlank(message = "类型不能为空")
        String dayType,

        @NotBlank(message = "名称不能为空")
        String name,

        Boolean statutory
) {
}
