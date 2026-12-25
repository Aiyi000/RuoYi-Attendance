package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;

import org.dromara.attendance.mapper.AttendanceGroupMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.domain.AttendanceGroupEntity;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.OvertimePolicyEntity;
import org.dromara.attendance.service.OvertimePolicyService;
import org.dromara.attendance.service.PermissionService;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 考勤组加班策略：列表公开给登录用户；配置仅 ADMIN/HR。 */
@RestController
@RequestMapping("/attendance/overtime-policies")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(prefix = "attendance", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OvertimePolicyController {
    private final AttendanceGroupMapper groupMapper;
    private final OvertimePolicyService policyService;
    private final EmployeeMapper employeeMapper;
    private final PermissionService permission;
    private final IamDirectoryMapper iam;

    OvertimePolicyController(AttendanceGroupMapper groupMapper, OvertimePolicyService policyService,
                             EmployeeMapper employeeMapper, PermissionService permission,
                             IamDirectoryMapper iam) {
        this.groupMapper = groupMapper;
        this.policyService = policyService;
        this.employeeMapper = employeeMapper;
        this.permission = permission;
        this.iam = iam;
    }

    /** 全部考勤组 + 策略：无策略的组返回默认 MANUAL。 */
    @SaCheckPermission("attendance:overtime-policy:read")
    @GetMapping
    public R<List<Map<String, Object>>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AttendanceGroupEntity g : groupMapper.selectList(null)) {
            OvertimePolicyEntity p = policyService.getPolicy(g.getId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("groupId", g.getId());
            m.put("groupName", g.getName());
            m.put("deptName", g.getDeptId() == null ? null : iam.deptNameById(g.getDeptId()));
            m.put("convertMode", p.getConvertMode());
            m.put("ratioWeekday", p.getRatioWeekday());
            m.put("ratioWeekend", p.getRatioWeekend());
            m.put("ratioHoliday", p.getRatioHoliday());
            out.add(m);
        }
        return R.ok(out);
    }

    /** 当前登录员工的有效策略（移动端提示用）：{mode, ratioWeekday, ratioWeekend, ratioHoliday, source}。 */
    @SaCheckPermission("attendance:overtime-policy:read")
    @GetMapping("/effective")
    public R<Map<String, Object>> effective() {
        EmployeeEntity employee = null;
        try {
            var me = permission.me();
            if (me.employeeId() != null) employee = employeeMapper.selectById(me.employeeId());
            if (employee == null) employee = employeeMapper.findByUserid(me.username()).orElse(null);
        } catch (Exception ignored) {
            // 未关联员工档案时返回全局默认
        }
        Map<String, Object> out = new LinkedHashMap<>(policyService.effectiveFor(employee));
        // 无流程级转换覆盖：source 只剩 GROUP（考勤组策略）/ DEFAULT（全局默认）
        String source = employee != null && employee.getGroupId() != null ? "GROUP" : "DEFAULT";
        out.put("source", source);
        return R.ok(out);
    }

    @SaCheckPermission("attendance:overtime-policy:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PutMapping("/{groupId}")
        public R<OvertimePolicyEntity> update(@PathVariable("groupId") Long groupId,
                                 @RequestBody OvertimePolicyEntity input) {
        permission.requireAdminOrHr();
        input.setGroupId(groupId);
        return R.ok(policyService.savePolicy(input));
    }
}
