package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.model.SaveShiftCommand;
import org.dromara.attendance.model.ShiftView;
import org.dromara.attendance.service.ShiftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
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
 * 班次管理 REST 控制器（多段/跨夜/适用部门，逻辑对齐原考勤系统）。
 *
 * <p>权限：读 attendance:shift:read 全角色（部门负责人列表只看可见部门可用班次）；
 * 新建/编辑/删除 attendance:shift:write（超级管理员+人事，原系统人事可删班次）。</p>
 */
@Tag(name = "Plugin - Attendance Shift", description = "班次管理（多段/跨夜/适用部门）")
@RestController
@RequestMapping("/attendance/shifts")
public class ShiftController {

    private final ShiftService service;

    public ShiftController(ShiftService service) {
        this.service = service;
    }

    @Operation(summary = "班次列表")
    @SaCheckPermission("attendance:shift:read")
    @GetMapping
    public R<List<ShiftView>> list() {
        return R.ok(service.list());
    }

    @Operation(summary = "已启用班次（可按部门过滤）")
    @SaCheckPermission("attendance:shift:read")
    @GetMapping("/enabled")
    public R<List<ShiftView>> listEnabled(
            @RequestParam(value = "deptId", required = false) Long deptId) {
        return R.ok(service.listEnabled(deptId));
    }

    @Operation(summary = "班次详情")
    @SaCheckPermission("attendance:shift:read")
    @GetMapping("/{id}")
    public R<ShiftView> get(@PathVariable Long id) {
        return R.ok(service.get(id));
    }

    @Operation(summary = "新建班次")
    @SaCheckPermission("attendance:shift:write")
    @Log(title = "考勤-新建班次", businessType = BusinessType.INSERT)
    @PostMapping
    public R<ShiftView> create(@Valid @RequestBody SaveShiftCommand cmd) {
        return R.ok(service.save(withId(null, cmd)));
    }

    @Operation(summary = "编辑班次")
    @SaCheckPermission("attendance:shift:write")
    @Log(title = "考勤-编辑班次", businessType = BusinessType.UPDATE)
    @PutMapping("/{id}")
    public R<ShiftView> update(@PathVariable Long id,
                                         @Valid @RequestBody SaveShiftCommand cmd) {
        return R.ok(service.save(withId(id, cmd)));
    }

    @Operation(summary = "删除班次")
    @SaCheckPermission("attendance:shift:write")
    @Log(title = "考勤-删除班次", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return R.ok();
    }

    private SaveShiftCommand withId(Long id, SaveShiftCommand cmd) {
        return new SaveShiftCommand(id, cmd.name(), cmd.code(), cmd.startTime(), cmd.endTime(),
                cmd.restMinutes(), cmd.color(), cmd.enabled(), cmd.allDepartments(),
                cmd.departmentIds(), cmd.segments(), cmd.remark());
    }
}
