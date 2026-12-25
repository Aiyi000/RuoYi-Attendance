package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.model.SaveWorkCalendarDayCommand;
import org.dromara.attendance.model.WorkCalendarDayView;
import org.dromara.attendance.service.WorkCalendarService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 节假日历 REST 控制器：例外日期（放假日/调休上班日/公司自定假）的查询与维护。
 *
 * <p>权限映射（对齐原考勤系统口径）：查询 attendance:calendar:read 全角色可读
 * （排班/月报标注、加班子类型展示都要用）；新建/编辑 attendance:calendar:write
 * （超级管理员 + 人事 HR）；删除 attendance:calendar:delete 仅超级管理员。
 * 写操作经平台 {@code @OperationLog} 审计落 sys_oper_log。</p>
 */
@Tag(name = "Plugin - Attendance Work Calendar", description = "节假日历（放假日/调休上班日/公司自定假）")
@RestController
@RequestMapping("/attendance/work-calendar")
public class WorkCalendarController {

    private final WorkCalendarService service;

    public WorkCalendarController(WorkCalendarService service) {
        this.service = service;
    }

    @Operation(summary = "查询某月例外日期（key 为日期字符串）")
    @SaCheckPermission("attendance:calendar:read")
    @GetMapping
    public R<Map<String, WorkCalendarDayView>> month(@RequestParam("year") int year,
                                                               @RequestParam("month") int month) {
        return R.ok(service.monthExceptions(year, month));
    }

    @Operation(summary = "查询某年全部例外日期（管理页列表）")
    @SaCheckPermission("attendance:calendar:read")
    @GetMapping("/year")
    public R<List<WorkCalendarDayView>> year(@RequestParam("year") int year) {
        return R.ok(service.yearExceptions(year));
    }

    @Operation(summary = "新建日历记录")
    @SaCheckPermission("attendance:calendar:write")
    @Log(title = "考勤-新建节假日历记录", businessType = BusinessType.INSERT)
    @PostMapping
    public R<WorkCalendarDayView> create(@Valid @RequestBody SaveWorkCalendarDayCommand cmd) {
        return R.ok(service.save(new SaveWorkCalendarDayCommand(
                null, cmd.calDate(), cmd.dayType(), cmd.name(), cmd.statutory())));
    }

    @Operation(summary = "编辑日历记录")
    @SaCheckPermission("attendance:calendar:write")
    @Log(title = "考勤-编辑节假日历记录", businessType = BusinessType.UPDATE)
    @PutMapping("/{id}")
    public R<WorkCalendarDayView> update(@PathVariable Long id,
                                                   @Valid @RequestBody SaveWorkCalendarDayCommand cmd) {
        return R.ok(service.save(new SaveWorkCalendarDayCommand(
                id, cmd.calDate(), cmd.dayType(), cmd.name(), cmd.statutory())));
    }

    @Operation(summary = "删除日历记录")
    @SaCheckPermission("attendance:calendar:delete")
    @Log(title = "考勤-删除节假日历记录", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return R.ok();
    }
}
