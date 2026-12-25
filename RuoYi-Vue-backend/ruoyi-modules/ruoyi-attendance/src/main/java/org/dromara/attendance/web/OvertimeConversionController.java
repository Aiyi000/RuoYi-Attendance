package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.service.ForbiddenException;

import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.OvertimeConversionMapper;
import org.dromara.attendance.mapper.UserMapper;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.OvertimeConversionEntity;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.service.OvertimeConversionService;
import org.dromara.attendance.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 加班转换处理：HR/ADMIN 看全部，DEPT_MANAGER 只看本部门；
 * 人工处理（decide）权限在 OvertimeConversionService 里再校验一次。
 */
@RestController
@RequestMapping("/attendance/overtime-conversions")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(prefix = "attendance", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OvertimeConversionController {
    private final OvertimeConversionMapper mapper;
    private final OvertimeConversionService service;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final PermissionService permission;

    OvertimeConversionController(OvertimeConversionMapper mapper, OvertimeConversionService service,
                                 EmployeeMapper employeeMapper, UserMapper userMapper, PermissionService permission) {
        this.mapper = mapper; this.service = service;
        this.employeeMapper = employeeMapper; this.userMapper = userMapper; this.permission = permission;
    }

    /** 转换记录列表：?status=PENDING/DECIDED；部门负责人只看本部门；普通员工只看自己的。 */
    @SaCheckPermission("attendance:overtime-conversion:read")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(value = "status", required = false) String status) {
        String scope = permission.deptScope();
        LambdaQueryWrapper<OvertimeConversionEntity> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) qw.eq(OvertimeConversionEntity::getStatus, status);
        if (permission.me().isEmployee()) {
            Long selfId = permission.selfEmployeeId();
            qw.eq(OvertimeConversionEntity::getEmployeeId, selfId == null ? -1L : selfId);
        } else if (scope != null) {
            qw.eq(OvertimeConversionEntity::getDeptName, scope);
        }
        qw.orderByDesc(OvertimeConversionEntity::getId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (OvertimeConversionEntity c : mapper.selectList(qw)) {
            out.add(toRow(c));
        }
        return R.ok(out);
    }

    /** 按审批单取转换记录：无记录返回 null，不要 404。 */
    @SaCheckPermission("attendance:overtime-conversion:read")
    @GetMapping("/by-approval/{approvalId}")
    public R<Map<String, Object>> byApproval(@PathVariable("approvalId") Long approvalId) {
        OvertimeConversionEntity c = mapper.findByApprovalId(approvalId).orElse(null);
        if (c == null) return null;
        if (permission.me().isEmployee()) {
            Long selfId = permission.selfEmployeeId();
            if (selfId == null || !selfId.equals(c.getEmployeeId())) {
                throw new ForbiddenException("无权查看他人的加班转换");
            }
            return R.ok(toRow(c));
        }
        String scope = permission.deptScope();
        if (scope != null && !scope.equals(c.getDeptName())) {
            throw new ForbiddenException("无权查看其他部门的加班转换");
        }
        return R.ok(toRow(c));
    }

    /** 人工处理：body {mode, compOffOvertimeHours, workOvertimeHours}。 */
    @SaCheckPermission("attendance:overtime-conversion:decide")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/decide")
        public R<OvertimeConversionEntity> decide(@PathVariable("id") Long id, @RequestBody Map<String, Object> body) {
        String mode = body.get("mode") == null ? null : String.valueOf(body.get("mode"));
        Double compOff = body.get("compOffOvertimeHours") == null ? null
                : Double.valueOf(String.valueOf(body.get("compOffOvertimeHours")));
        Double work = body.get("workOvertimeHours") == null ? null
                : Double.valueOf(String.valueOf(body.get("workOvertimeHours")));
        return R.ok(service.decide(id, mode, compOff, work));
    }

    private Map<String, Object> toRow(OvertimeConversionEntity c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("approvalId", c.getApprovalId());
        m.put("employeeId", c.getEmployeeId());
        EmployeeEntity e = c.getEmployeeId() == null ? null : employeeMapper.selectById(c.getEmployeeId());
        m.put("employeeName", e == null ? null : e.getName());
        m.put("deptName", c.getDeptName());
        m.put("overtimeDate", c.getOvertimeDate());
        m.put("overtimeHours", c.getOvertimeHours());
        m.put("subType", c.getSubType());
        m.put("mode", c.getMode());
        m.put("status", c.getStatus());
        m.put("compOffHours", c.getCompOffHours());
        m.put("workHours", c.getWorkHours());
        m.put("ratioApplied", c.getRatioApplied());
        m.put("decidedBy", c.getDecidedBy());
        // 决定人姓名（只返 userId 时前端会直接显示数字，见验证记录）。
        User decidedByUser = c.getDecidedBy() == null ? null : userMapper.selectById(c.getDecidedBy());
        m.put("decidedByName", decidedByUser == null ? null
                : (decidedByUser.getDisplayName() == null || decidedByUser.getDisplayName().isBlank()
                        ? decidedByUser.getUsername() : decidedByUser.getDisplayName()));
        m.put("decidedAt", c.getDecidedAt());
        m.put("expiresAt", c.getExpiresAt());
        m.put("createdAt", c.getCreateTime());
        m.put("updatedAt", c.getUpdateTime());
        return m;
    }
}
