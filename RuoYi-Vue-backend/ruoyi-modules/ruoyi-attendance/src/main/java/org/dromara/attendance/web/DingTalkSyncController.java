package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.domain.SyncRunEntity;
import org.dromara.attendance.service.DingTalkAttendanceSyncService;
import org.dromara.attendance.service.DingTalkClient;
import org.dromara.attendance.service.DingTalkPeopleSyncService;
import org.dromara.attendance.service.DingTalkSyncService;
import org.dromara.attendance.service.PermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * 钉钉同步接口（阶段 2d 平移原 /api/dingtalk/*）。
 *
 * <p>权限口径：状态/同步记录 attendance:dingtalk:read（超管+人事）；
 * 人员同步/打卡手动同步 attendance:dingtalk:sync（超管+人事，任务口径；
 * 原系统人员同步仅管理员，此处按 2d 任务放宽到人事）；
 * 请假状态同步/年假推送/全部透传 attendance:dingtalk:admin（仅超管，
 * 含原系统曾修过的班次详情透传缺管理员校验——此处全透传统一超管，不带洞过来）。
 * 服务层另有 requireAdmin/requireAdminOrHr 双层校验。</p>
 */
@Tag(name = "Plugin - Attendance DingTalk", description = "钉钉同步/透传")
@RestController
@RequestMapping("/attendance/dingtalk")
public class DingTalkSyncController {

    private final DingTalkSyncService syncService;
    private final DingTalkAttendanceSyncService dailySyncService;
    private final DingTalkPeopleSyncService peopleSyncService;
    private final DingTalkClient client;
    private final PermissionService permission;

    public DingTalkSyncController(DingTalkSyncService syncService,
                                  DingTalkAttendanceSyncService dailySyncService,
                                  DingTalkPeopleSyncService peopleSyncService,
                                  DingTalkClient client, PermissionService permission) {
        this.syncService = syncService;
        this.dailySyncService = dailySyncService;
        this.peopleSyncService = peopleSyncService;
        this.client = client;
        this.permission = permission;
    }

    @Operation(summary = "钉钉同步模式状态")
    @SaCheckPermission("attendance:dingtalk:read")
    @GetMapping("/status")
    public R<Map<String, Object>> status() {
        permission.requireAdminOrHr();
        return R.ok(syncService.status());
    }

    @Operation(summary = "同步钉钉人员（考勤组成员→员工档案，不覆盖已有考勤组）")
    @SaCheckPermission("attendance:dingtalk:sync")
    @Log(title = "考勤-同步钉钉人员", businessType = BusinessType.UPDATE)
    @PostMapping("/sync-people")
    public R<Map<String, Object>> syncPeople(
            @RequestParam(value = "groupId", required = false) String groupId) {
        permission.requireAdminOrHr();
        return R.ok(DingTalkPeopleSyncService.toMap(peopleSyncService.syncEmployees(groupId)));
    }

    @Operation(summary = "手动同步打卡记录（失败整单回滚，返回体 status 区分）")
    @SaCheckPermission("attendance:dingtalk:sync")
    @Log(title = "考勤-手动同步钉钉打卡", businessType = BusinessType.UPDATE)
    @PostMapping("/sync-attendance")
    public R<Map<String, Object>> syncAttendance(
            @RequestParam("start") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam("end") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
            @RequestParam(value = "dept", required = false) String dept) {
        permission.requireAdminOrHr();
        return R.ok(dailySyncService.syncRange(start, end,
                dept == null || dept.isBlank() ? null : dept.trim(),
                "MANUAL", permission.me().userId(), permission.me().displayName()));
    }

    @Operation(summary = "同步记录列表（分页，最新在前）")
    @SaCheckPermission("attendance:dingtalk:read")
    @GetMapping("/sync-runs")
    public R<Page<SyncRunEntity>> syncRuns(
            @RequestParam(value = "page", defaultValue = "1") long page,
            @RequestParam(value = "size", defaultValue = "10") long size) {
        permission.requireAdminOrHr();
        return R.ok(dailySyncService.listRuns(page, size));
    }

    @Operation(summary = "同步请假状态（getleavestatus，仅超管）")
    @SaCheckPermission("attendance:dingtalk:admin")
    @Log(title = "考勤-同步钉钉请假状态", businessType = BusinessType.UPDATE)
    @PostMapping("/sync-leave-status")
    public R<Map<String, Object>> syncLeaveStatus(
            @RequestParam("start") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam("end") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end) {
        permission.requireAdmin();
        return R.ok(syncService.syncLeaveStatus(start, end));
    }

    @Operation(summary = "推送剩余年假到钉钉（仅超管）")
    @SaCheckPermission("attendance:dingtalk:admin")
    @Log(title = "考勤-推送年假余额到钉钉", businessType = BusinessType.OTHER)
    @PostMapping("/holiday-balance/push")
    public R<Map<String, Object>> pushAnnualBalance(
            @RequestParam(value = "year", required = false) Integer yearParam) {
        permission.requireAdmin();
        int year = yearParam != null ? yearParam : LocalDate.now().getYear();
        return R.ok(syncService.pushAnnualBalanceToDingTalk(year));
    }

    @Operation(summary = "初始化钉钉假期额度（透传，仅超管）")
    @SaCheckPermission("attendance:dingtalk:admin")
    @Log(title = "考勤-初始化钉钉假期额度", businessType = BusinessType.OTHER)
    @PostMapping("/holiday-balance/init")
    public R<JsonNode> initVacationQuota(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(syncService.initVacationQuota(body));
    }

    // ------------------------------------------------------------ 透传（全部仅超管）

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/schedules/listbyday")
    public R<JsonNode> listScheduleByDay(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.listScheduleByDay(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/schedules/listbyusers")
    public R<JsonNode> listScheduleByUsers(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.listScheduleByUsers(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/schedules/result/listbyids")
    public R<JsonNode> listScheduleResultByIds(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.listScheduleResultByIds(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/schedules/listschedule")
    public R<JsonNode> listSchedule(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.listSchedule(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/schedules/shift/listbydays")
    public R<JsonNode> listScheduleSummaries(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.listScheduleSummaries(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/schedules/group/schedule/async")
    public R<JsonNode> scheduleGroupAsync(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.scheduleGroupAsync(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @GetMapping("/shift/{shiftId}")
    public R<JsonNode> getShiftDetail(@PathVariable("shiftId") long shiftId,
                                                @RequestParam("opUserId") String opUserId) {
        permission.requireAdmin();
        return R.ok(client.getShiftDetail(client.legacyToken(), opUserId, shiftId));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/shifts/list")
    public R<JsonNode> listShifts(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.listShifts(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/shifts/search")
    public R<JsonNode> searchShift(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.searchShift(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/groups/simple")
    public R<JsonNode> getSimpleGroups(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.getSimpleGroups(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/punch/list")
    public R<JsonNode> getPunchResult(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.getPunchResult(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/punch/listrecord")
    public R<JsonNode> getPunchDetails(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.getPunchDetails(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/report/isopensmartreport")
    public R<JsonNode> isOpenSmartReport(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.isOpenSmartReport(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/report/getattcolumns")
    public R<JsonNode> getAttColumns(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.getAttColumns(client.legacyToken(), body));
    }

    @SaCheckPermission("attendance:dingtalk:admin")
    @PostMapping("/report/getcolumnval")
    public R<JsonNode> getColumnVal(@RequestBody Map<String, Object> body) {
        permission.requireAdmin();
        return R.ok(client.getColumnVal(client.legacyToken(), body));
    }
}
