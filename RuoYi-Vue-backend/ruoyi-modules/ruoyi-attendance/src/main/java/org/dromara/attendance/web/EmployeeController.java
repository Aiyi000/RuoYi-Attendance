package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.model.DepartmentOptionView;
import org.dromara.attendance.model.EmployeeView;
import org.dromara.attendance.model.SaveEmployeeCommand;
import org.dromara.attendance.service.EmployeeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 员工扩展档案 REST 控制器（部门/账号主数据在平台 IAM，这里只维护考勤扩展字段）。
 *
 * <p>权限：读 attendance:employee:read 全角色（行级范围服务层过滤：部门负责人看本部门及下级、
 * 普通员工只看自己）；增改 attendance:employee:write（超级管理员+人事）。
 * 钉钉人员同步阶段 2d 再接。</p>
 */
@Tag(name = "Plugin - Attendance Employee", description = "员工扩展档案（关联 IAM 账号/部门）")
@RestController
@RequestMapping("/attendance/employees")
public class EmployeeController {

    private final EmployeeService service;

    public EmployeeController(EmployeeService service) {
        this.service = service;
    }

    @Operation(summary = "人员列表（按数据范围过滤）")
    @SaCheckPermission("attendance:employee:read")
    @GetMapping
    public R<List<EmployeeView>> list() {
        return R.ok(service.list());
    }

    @Operation(summary = "部门下拉（读 IAM 部门树，按数据范围过滤）")
    @SaCheckPermission("attendance:employee:read")
    @GetMapping("/departments")
    public R<List<DepartmentOptionView>> departments() {
        return R.ok(service.departments());
    }

    @Operation(summary = "员工详情")
    @SaCheckPermission("attendance:employee:read")
    @GetMapping("/{id}")
    public R<EmployeeView> get(@PathVariable Long id) {
        return R.ok(service.get(id));
    }

    @Operation(summary = "新建员工档案")
    @SaCheckPermission("attendance:employee:write")
    @Log(title = "考勤-新建员工档案", businessType = BusinessType.INSERT)
    @PostMapping
    public R<EmployeeView> create(@Valid @RequestBody SaveEmployeeCommand cmd) {
        return R.ok(service.save(new SaveEmployeeCommand(null, cmd.userId(), cmd.name(),
                cmd.deptId(), cmd.dingtalkUserid(), cmd.dingtalkUnionid(), cmd.mobile(), cmd.hireDate(),
                cmd.groupId(), cmd.sortOrder(), cmd.status())));
    }

    @Operation(summary = "编辑员工档案")
    @SaCheckPermission("attendance:employee:write")
    @Log(title = "考勤-编辑员工档案", businessType = BusinessType.UPDATE)
    @PutMapping("/{id}")
    public R<EmployeeView> update(@PathVariable Long id,
                                            @Valid @RequestBody SaveEmployeeCommand cmd) {
        return R.ok(service.save(new SaveEmployeeCommand(id, cmd.userId(), cmd.name(),
                cmd.deptId(), cmd.dingtalkUserid(), cmd.dingtalkUnionid(), cmd.mobile(), cmd.hireDate(),
                cmd.groupId(), cmd.sortOrder(), cmd.status())));
    }
}
