package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.service.ForbiddenException;

import org.dromara.attendance.domain.*;
import org.dromara.attendance.mapper.*;
import org.dromara.attendance.service.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/attendance/holiday-balances")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(prefix = "attendance", name = "enabled", havingValue = "true", matchIfMissing = true)
public class HolidayController {
    private final HolidayBalanceMapper repo;
    private final HolidayService service;
    private final EmployeeMapper employeeRepo;
    private final PermissionService permission;
    HolidayController(HolidayBalanceMapper r, HolidayService s, EmployeeMapper e, PermissionService p) {
        this.repo = r; this.service = s; this.employeeRepo = e; this.permission = p;
    }

    /** 假期余额：部门负责人只能看到本部门员工。 */
    @SaCheckPermission("attendance:leave-balance:read")
    @GetMapping public R<List<Map<String, Object>>> list(@RequestParam(value = "year", required = false) Integer yearParam) {
        int year = yearParam != null ? yearParam : LocalDate.now().getYear();
        List<Map<String, Object>> out = new ArrayList<>();
        for (EmployeeEntity e : permission.filterEmployees(employeeRepo.selectList(null))) {
            HolidayBalance b = service.getOrCreate(e.getId(), year);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("employeeId", e.getId()); m.put("userid", e.getDingtalkUserid()); m.put("name", e.getName());
            m.put("deptName", e.getDeptName()); m.put("year", year);
            m.put("annualTotal", b.getAnnualTotal()); m.put("annualUsed", b.getAnnualUsed());
            m.put("annualRemaining", b.getAnnualRemaining());
            m.put("annualTotalDays", b.getAnnualTotal() / 8.0);
            m.put("annualRemainingDays", b.getAnnualRemaining() / 8.0);
            m.put("sickUsed", b.getSickUsed()); m.put("personalUsed", b.getPersonalUsed());
            out.add(m);
        }
        return R.ok(out);
    }

    /** 重新计算本年年假（全局操作，仅管理员；人事由拦截器拦）。 */
    @SaCheckPermission("attendance:leave-balance:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/recalculate")
        public R<List<HolidayBalance>> recalc(@RequestParam(value = "year", required = false) Integer yearParam) {
        int year = yearParam != null ? yearParam : LocalDate.now().getYear();
        permission.requireAdmin();
        return R.ok(service.recalculateYear(year));
    }
}
