package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.model.GroupOptionView;
import org.dromara.attendance.model.GroupView;
import org.dromara.attendance.model.SaveGroupCommand;
import org.dromara.attendance.service.AttendanceGroupService;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * 自定义考勤组 REST 控制器（整部门快照/挑人/跨部门，一人一组）。
 *
 * <p>权限：读 attendance:group:read 全角色（成员按数据范围过滤、空组仅超级管理员/人事可见）；
 * 新建/编辑 attendance:group:write（超级管理员+人事）；删除 attendance:group:delete
 * （仅超级管理员，成员变未分组、加班策略连带删除）。</p>
 */
@Tag(name = "Plugin - Attendance Group", description = "自定义考勤组管理")
@RestController
@RequestMapping("/attendance/groups")
public class AttendanceGroupController {

    private final AttendanceGroupService service;

    public AttendanceGroupController(AttendanceGroupService service) {
        this.service = service;
    }

    @Operation(summary = "考勤组列表（含可见成员与加班策略模式）")
    @SaCheckPermission("attendance:group:read")
    @GetMapping
    public R<List<GroupView>> list() {
        return R.ok(service.list());
    }

    @Operation(summary = "考勤组下拉选项（排班/月报用，含未分组）")
    @SaCheckPermission("attendance:group:read")
    @GetMapping("/options")
    public R<List<GroupOptionView>> options() {
        return R.ok(service.options());
    }

    @Operation(summary = "新建考勤组")
    @SaCheckPermission("attendance:group:write")
    @Log(title = "考勤-新建考勤组", businessType = BusinessType.INSERT)
    @PostMapping
    public R<GroupView> create(@Valid @RequestBody SaveGroupCommand cmd) {
        return R.ok(service.create(cmd));
    }

    @Operation(summary = "编辑考勤组（改名+全量替换成员）")
    @SaCheckPermission("attendance:group:write")
    @Log(title = "考勤-编辑考勤组", businessType = BusinessType.UPDATE)
    @PutMapping("/{groupId}")
    public R<GroupView> update(@PathVariable Long groupId,
                                         @Valid @RequestBody SaveGroupCommand cmd) {
        return R.ok(service.update(groupId, cmd));
    }

    @Operation(summary = "删除考勤组（仅超级管理员）")
    @SaCheckPermission("attendance:group:delete")
    @Log(title = "考勤-删除考勤组", businessType = BusinessType.DELETE)
    @DeleteMapping("/{groupId}")
    public R<Map<String, Object>> delete(@PathVariable Long groupId) {
        int cleared = service.delete(groupId);
        return R.ok(Map.of("groupId", groupId, "clearedMembers", cleared));
    }
}
