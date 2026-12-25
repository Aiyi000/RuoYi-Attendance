package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.model.BatchScheduleCommand;
import org.dromara.attendance.model.MonthGridView;
import org.dromara.attendance.model.ReorderEmployeesCommand;
import org.dromara.attendance.model.SaveMonthGridCommand;
import org.dromara.attendance.model.SaveMonthGridResult;
import org.dromara.attendance.model.ScheduleView;
import org.dromara.attendance.service.ScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 排班 REST 控制器（月网格/批量/行顺序，逻辑对齐原考勤系统）。
 *
 * <p>权限：读 attendance:schedule:read 全角色（负责人只看本部门及下级、员工只看自己一行）；
 * 写 attendance:schedule:write 仅超级管理员+部门负责人，人事不可改排班
 * （兼任负责人时服务层再按角色拦截）。</p>
 */
@Tag(name = "Plugin - Attendance Schedule", description = "月度排班/批量排班/行顺序")
@RestController
@RequestMapping("/attendance/schedules")
public class ScheduleController {

    private final ScheduleService service;

    public ScheduleController(ScheduleService service) {
        this.service = service;
    }

    @Operation(summary = "排班列表")
    @SaCheckPermission("attendance:schedule:read")
    @GetMapping
    public R<List<ScheduleView>> list(
            @RequestParam(value = "date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "employeeId", required = false) Long employeeId) {
        return R.ok(service.list(date, employeeId));
    }

    @Operation(summary = "月度排班表")
    @SaCheckPermission("attendance:schedule:read")
    @GetMapping("/grid")
    public R<MonthGridView> grid(
            @RequestParam(value = "groupId", required = false) Long groupId,
            @RequestParam("year") int year,
            @RequestParam("month") int month) {
        return R.ok(service.monthGrid(groupId, year, month));
    }

    @Operation(summary = "保存月度排班表（整月原子）")
    @SaCheckPermission("attendance:schedule:write")
    @Log(title = "考勤-保存月度排班", businessType = BusinessType.UPDATE)
    @PostMapping("/grid")
    public R<SaveMonthGridResult> saveGrid(@Valid @RequestBody SaveMonthGridCommand cmd) {
        return R.ok(service.saveMonthGrid(cmd));
    }

    @Operation(summary = "批量排班（可跳过休息日）")
    @SaCheckPermission("attendance:schedule:write")
    @Log(title = "考勤-批量排班", businessType = BusinessType.OTHER)
    @PostMapping("/batch")
    public R<List<ScheduleView>> batch(@Valid @RequestBody BatchScheduleCommand cmd) {
        return R.ok(service.batch(cmd));
    }

    @Operation(summary = "调整部门员工行顺序")
    @SaCheckPermission("attendance:schedule:write")
    @Log(title = "考勤-调整员工行顺序", businessType = BusinessType.OTHER)
    @PutMapping("/order")
    public R<Void> reorder(@Valid @RequestBody ReorderEmployeesCommand cmd) {
        service.reorder(cmd);
        return R.ok();
    }
}
