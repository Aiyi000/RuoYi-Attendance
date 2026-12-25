package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.dromara.attendance.config.AttendanceDingTalkProperties;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.PunchRecordEntity;
import org.dromara.attendance.domain.Role;
import org.dromara.attendance.domain.ScheduleEntity;
import org.dromara.attendance.domain.ShiftEntity;
import org.dromara.attendance.domain.SyncRunEntity;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.mapper.LeaveMapper;
import org.dromara.attendance.mapper.PunchRecordMapper;
import org.dromara.attendance.mapper.ScheduleMapper;
import org.dromara.attendance.mapper.ShiftMapper;
import org.dromara.attendance.mapper.SyncRunMapper;
import org.dromara.attendance.mapper.UserMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * 钉钉考勤每日同步（阶段 2d 平移原 DingTalkAttendanceSyncService）。
 *
 * <p>主接口 /attendance/list（批量打卡结果）+ 补充 /attendance/listrecord（明细），
 * 50 人一批、7 天一段分页拉全。两阶段：拉取无事务放内存；写库单事务幂等 upsert，
 * 任一失败整单回滚零落库，台账在独立事务置 FAILED + 操作日志 + 通知超管/人事。
 * 无效打卡（invalidRecordType 有值）不计入打卡时间，只留 rawJson。
 * mock 模式手动同步走演示生成（按排班生成、请假/缺勤不生成），定时任务跳过。
 * 同步成功后对范围内日期触发每日核对重算（原系统靠 01:00 核对任务，
 * 2d 按任务口径补同步后重算，核对本身幂等）。</p>
 */
@Service
public class DingTalkAttendanceSyncService {

    private static final Logger log = LoggerFactory.getLogger(DingTalkAttendanceSyncService.class);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<Integer> TOKEN_ERRCODES = Set.of(40001, 41001, 42001);
    private static final Map<String, Integer> TIME_RESULT_SEVERITY = Map.of(
            "Normal", 0, "NotSigned", 2, "Early", 3, "Late", 4, "SeriousLate", 5, "Absenteeism", 6);
    private static final Map<String, Integer> LOCATION_SEVERITY = Map.of(
            "Normal", 0, "NotSigned", 2, "Outside", 3);
    private static final int RAW_JSON_MAX = 60000;

    private final DingTalkClient client;
    private final AttendanceDingTalkProperties props;
    private final EmployeeMapper employeeMapper;
    private final IamDirectoryMapper iamDirectory;
    private final PunchRecordMapper recordMapper;
    private final SyncRunMapper syncRunMapper;
    private final UserMapper userMapper;
    private final ScheduleMapper scheduleMapper;
    private final ShiftMapper shiftMapper;
    private final ShiftService shiftService;
    private final LeaveMapper leaveMapper;
    private final DailyCheckService dailyCheckService;
    private final OperationLogService operationLogService;
    private final NotificationService notificationService;
    private final TransactionTemplate tx;
    private final TransactionTemplate txRequiresNew;

    @Value("${attendance.check.late-tolerance-minutes:15}")
    private int lateTolerance;
    @Value("${attendance.check.early-tolerance-minutes:15}")
    private int earlyTolerance;

    public DingTalkAttendanceSyncService(DingTalkClient client, EmployeeMapper employeeMapper,
                                         IamDirectoryMapper iamDirectory,
                                         PunchRecordMapper recordMapper, SyncRunMapper syncRunMapper,
                                         UserMapper userMapper, ScheduleMapper scheduleMapper,
                                         ShiftMapper shiftMapper, ShiftService shiftService,
                                         LeaveMapper leaveMapper, DailyCheckService dailyCheckService,
                                         OperationLogService operationLogService,
                                         NotificationService notificationService,
                                         PlatformTransactionManager txManager) {
        this.client = client;
        this.props = client.properties();
        this.employeeMapper = employeeMapper;
        this.iamDirectory = iamDirectory;
        this.recordMapper = recordMapper;
        this.syncRunMapper = syncRunMapper;
        this.userMapper = userMapper;
        this.scheduleMapper = scheduleMapper;
        this.shiftMapper = shiftMapper;
        this.shiftService = shiftService;
        this.leaveMapper = leaveMapper;
        this.dailyCheckService = dailyCheckService;
        this.operationLogService = operationLogService;
        this.notificationService = notificationService;
        this.tx = new TransactionTemplate(txManager);
        this.txRequiresNew = new TransactionTemplate(txManager);
        this.txRequiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 同步记录分页（最新在前）。 */
    public com.baomidou.mybatisplus.extension.plugins.pagination.Page<SyncRunEntity> listRuns(long page, long size) {
        return syncRunMapper.selectPage(
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(page, size),
                new LambdaQueryWrapper<SyncRunEntity>().orderByDesc(SyncRunEntity::getId));
    }

    public boolean isSyncEnabled() {
        return props.getSync().isEnabled();
    }

    public int getLookbackDays() {
        return props.getSync().getLookbackDays();
    }

    /** 同步失败异常（拉取/校验/errcode 非 0）。 */
    public static class DingTalkSyncException extends RuntimeException {
        public DingTalkSyncException(String message) {
            super(message);
        }

        public DingTalkSyncException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 同步一段日期（手动/定时共用）。失败 HTTP 仍 200，返回体 status=FAILED 区分（原口径）。
     * deptName 可选，只同步该部门员工。
     */
    public Map<String, Object> syncRange(LocalDate start, LocalDate end, String deptName,
                                         String triggeredBy, Long operatorId, String operatorName) {
        if (start == null || end == null || end.isBefore(start)) {
            throw new AttendanceBusinessException("同步日期范围无效：start=" + start + "，end=" + end);
        }
        long t0 = System.currentTimeMillis();
        SyncRunEntity run = createRun(start, end, deptName, triggeredBy, operatorId, operatorName);
        String source = client.isMockMode() ? "MOCK" : "DINGTALK";
        FetchOutcome fetched = null;
        try {
            fetched = client.isMockMode() ? fetchMock(start, end, deptName) : fetchReal(start, end, deptName);
            WriteOutcome written = writeAll(fetched.days);
            long durationMs = System.currentTimeMillis() - t0;
            final int totalUsers = fetched.totalUsers;
            final int skippedUsers = fetched.skippedUsers;
            txRequiresNew.executeWithoutResult(s -> {
                run.setStatus("SUCCESS");
                run.setTotalUsers(totalUsers);
                run.setSuccessCount(written.employeesWritten);
                run.setFailCount(0);
                run.setNewRecords(written.newRecords);
                run.setUpdatedRecords(written.updatedRecords);
                run.setSkippedUsers(skippedUsers);
                run.setDurationMs(durationMs);
                syncRunMapper.updateById(run);
            });
            operationLogService.log("钉钉同步", "钉钉考勤每日同步", "SyncRun", String.valueOf(run.getId()),
                    "同步 " + start + " 至 " + end + "（" + ("SCHEDULED".equals(triggeredBy) ? "定时任务" : "手动同步")
                            + (deptName == null ? "，全部部门" : "，" + deptName) + "）：" + fetched.totalUsers
                            + " 人，新增 " + written.newRecords + " 条、更新 " + written.updatedRecords + " 条打卡记录",
                    deptName);
            // 同步后核对重算（幂等；重算失败不推翻已成功的同步，只记日志）
            int recheckedDays = 0;
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                try {
                    dailyCheckService.runCheck(d, null);
                    recheckedDays++;
                } catch (Exception e) {
                    log.warn("同步后核对重算失败（{}）：{}", d, e.getMessage());
                }
            }
            Map<String, Object> m = resultMap(run, source, start, end, deptName, triggeredBy);
            m.put("status", "SUCCESS");
            m.put("durationMs", durationMs);
            m.put("emptyDays", fetched.emptyDays);
            m.put("recheckedDays", recheckedDays);
            return m;
        } catch (Exception e) {
            long durationMs = System.currentTimeMillis() - t0;
            String error = e.getMessage() == null ? e.toString() : e.getMessage();
            log.error("钉钉考勤同步失败（runId={}，{} 至 {}）：{}", run.getId(), start, end, error, e);
            if (fetched != null) {
                run.setTotalUsers(fetched.totalUsers);
            }
            failRun(run, error, durationMs);
            operationLogService.log("钉钉同步", "钉钉考勤同步失败", "SyncRun", String.valueOf(run.getId()),
                    "同步 " + start + " 至 " + end + "（" + ("SCHEDULED".equals(triggeredBy) ? "定时任务" : "手动同步")
                            + (deptName == null ? "，全部部门" : "，" + deptName) + "）失败，已回滚，未保存任何打卡记录："
                            + truncate(error, 400),
                    deptName);
            notifyAdminsOnFailure(start, end, triggeredBy, error);
            Map<String, Object> m = resultMap(run, source, start, end, deptName, triggeredBy);
            m.put("status", "FAILED");
            m.put("durationMs", durationMs);
            m.put("error", error);
            return m;
        }
    }

    private SyncRunEntity createRun(LocalDate start, LocalDate end, String deptName,
                                    String triggeredBy, Long operatorId, String operatorName) {
        SyncRunEntity run = new SyncRunEntity();
        run.setStartDate(start);
        run.setEndDate(end);
        run.setDeptName(deptName);
        run.setStatus("RUNNING");
        run.setTriggeredBy(triggeredBy);
        run.setOperatorId(operatorId);
        run.setOperatorName(operatorName);
        txRequiresNew.executeWithoutResult(s -> syncRunMapper.insert(run));
        return run;
    }

    private void failRun(SyncRunEntity run, String error, long durationMs) {
        try {
            txRequiresNew.executeWithoutResult(s -> {
                run.setStatus("FAILED");
                run.setErrorMessage(truncate(error, 2000));
                run.setDurationMs(durationMs);
                syncRunMapper.updateById(run);
            });
        } catch (Exception ex) {
            log.error("同步记录置 FAILED 失败（runId={}）：{}", run.getId(), ex.getMessage(), ex);
        }
    }

    private void notifyAdminsOnFailure(LocalDate start, LocalDate end, String triggeredBy, String error) {
        try {
            List<Long> userIds = new ArrayList<>();
            for (Role role : List.of(Role.ADMIN, Role.HR)) {
                for (User u : userMapper.findByRole(role)) {
                    if (u.isEnabled()) {
                        userIds.add(u.getId());
                    }
                }
            }
            notificationService.notifyUsers(userIds, "SYSTEM", "钉钉考勤同步失败",
                    "钉钉考勤同步失败（" + start + " 至 " + end + "，"
                            + ("SCHEDULED".equals(triggeredBy) ? "定时任务" : "手动同步") + "）："
                            + truncate(error, 400) + "（已回滚，未保存任何打卡记录；详见操作日志与同步记录）",
                    null);
        } catch (Exception ex) {
            log.error("同步失败通知发送失败：{}", ex.getMessage(), ex);
        }
    }

    private Map<String, Object> resultMap(SyncRunEntity run, String source, LocalDate start, LocalDate end,
                                          String deptName, String triggeredBy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runId", run.getId());
        m.put("source", source);
        m.put("start", start.toString());
        m.put("end", end.toString());
        m.put("dept", deptName);
        m.put("triggeredBy", triggeredBy);
        m.put("totalUsers", run.getTotalUsers());
        m.put("successCount", run.getSuccessCount());
        m.put("failCount", run.getFailCount());
        m.put("newRecords", run.getNewRecords());
        m.put("updatedRecords", run.getUpdatedRecords());
        m.put("skippedUsers", run.getSkippedUsers());
        m.put("records", (run.getNewRecords() == null ? 0 : run.getNewRecords())
                + (run.getUpdatedRecords() == null ? 0 : run.getUpdatedRecords()));
        m.put("employees", run.getTotalUsers());
        return m;
    }

    private static class FetchOutcome {
        final List<DayRecord> days;
        final int totalUsers;
        final int skippedUsers;
        final int emptyDays;

        FetchOutcome(List<DayRecord> days, int totalUsers, int skippedUsers, int emptyDays) {
            this.days = days;
            this.totalUsers = totalUsers;
            this.skippedUsers = skippedUsers;
            this.emptyDays = emptyDays;
        }
    }

    private static class DayRecord {
        Long employeeId;
        LocalDate workDate;
        List<LocalTime> punches = new ArrayList<>();
        String timeResult;
        String locationResult;
        String isLegal;
        String invalidRecordType;
        String invalidRecordMsg;
        String sourceType;
        String deviceId;
        Long classId;
        Long groupId;
        Long planId;
        String rawJson;
        String source;
    }

    private static class WriteOutcome {
        int newRecords;
        int updatedRecords;
        int employeesWritten;
    }

    // ------------------------------------------------------------ mock 拉取

    /** 演示拉取：按排班生成打卡（请假不生成、roll==0 缺勤、个别迟到/早退，原 mock 口径）。 */
    private FetchOutcome fetchMock(LocalDate start, LocalDate end, String deptName) {
        List<DayRecord> days = new ArrayList<>();
        Set<Long> users = new LinkedHashSet<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            Random random = new Random(d.toEpochDay());
            List<ScheduleEntity> schedules = scheduleMapper.selectList(
                    new LambdaQueryWrapper<ScheduleEntity>().eq(ScheduleEntity::getWorkDate, d));
            for (ScheduleEntity sch : schedules) {
                EmployeeEntity e = employeeMapper.selectById(sch.getEmployeeId());
                if (e == null) {
                    continue;
                }
                if (deptName != null && !deptName.equals(deptNameOf(e))) {
                    continue;
                }
                if (!leaveMapper.findApprovedOnDate(sch.getEmployeeId(), d).isEmpty()) {
                    continue;
                }
                List<SegmentCheck.SegDef> defs = defsOf(sch);
                int roll = random.nextInt(10);
                if (roll == 0 || defs.isEmpty()) {
                    continue;
                }
                List<LocalTime> punches = new ArrayList<>();
                for (int i = 0; i < defs.size(); i++) {
                    SegmentCheck.SegDef def = defs.get(i);
                    LocalTime in = def.start().plusMinutes(random.nextInt(6));
                    LocalTime out = def.end().minusMinutes(random.nextInt(6));
                    if (roll == 1 && i == 0) {
                        in = def.start().plusMinutes(25);
                    }
                    if (roll == 2 && i == defs.size() - 1) {
                        out = def.end().minusMinutes(30);
                    }
                    punches.add(in);
                    punches.add(out);
                }
                users.add(e.getId());
                DayRecord day = new DayRecord();
                day.employeeId = e.getId();
                day.workDate = d;
                day.punches = punches;
                day.source = "MOCK";
                day.timeResult = deriveMockTimeResult(sch, punches);
                day.locationResult = "Normal";
                day.isLegal = "Y";
                day.rawJson = "{\"mock\":true,\"punches\":" + Jsons.write(punches) + "}";
                days.add(day);
            }
        }
        return new FetchOutcome(days, users.size(), 0, 0);
    }

    private String deptNameOf(EmployeeEntity e) {
        return e.getDeptId() == null ? null : iamDirectory.deptNameById(e.getDeptId());
    }

    private List<SegmentCheck.SegDef> defsOf(ScheduleEntity sch) {
        if (sch.getShiftId() != null) {
            ShiftEntity shift = shiftMapper.selectById(sch.getShiftId());
            if (shift != null) {
                return SegmentCheck.segmentsOf(shift, shiftService.segmentsOf(shift.getId()));
            }
        }
        return SegmentCheck.singleSegment(sch.getStartTime(), sch.getEndTime());
    }

    private String deriveMockTimeResult(ScheduleEntity sch, List<LocalTime> punches) {
        if (punches == null || punches.isEmpty()) {
            return "NotSigned";
        }
        List<SegmentCheck.SegDef> defs = defsOf(sch);
        if (defs.isEmpty() || defs.get(0).start() == null) {
            return "Normal";
        }
        LocalTime first = punches.get(0);
        LocalTime last = punches.get(punches.size() - 1);
        if (first.isAfter(defs.get(0).start().plusMinutes(lateTolerance))) {
            return "Late";
        }
        SegmentCheck.SegDef lastDef = defs.get(defs.size() - 1);
        boolean overnight = lastDef.end() != null && lastDef.start() != null
                && !lastDef.end().isAfter(lastDef.start());
        if (!overnight && lastDef.end() != null && last.isBefore(lastDef.end().minusMinutes(earlyTolerance))) {
            return "Early";
        }
        return "Normal";
    }

    // ------------------------------------------------------------ 真实拉取

    private FetchOutcome fetchReal(LocalDate start, LocalDate end, String deptName) {
        List<EmployeeEntity> employees = deptName == null
                ? employeeMapper.selectList(null)
                : employeeMapper.findByDeptName(deptName);
        List<EmployeeEntity> targets = employees.stream()
                .filter(e -> e.getDingtalkUserid() != null && !e.getDingtalkUserid().isBlank())
                .toList();
        Map<String, EmployeeEntity> byUserid = new HashMap<>();
        targets.forEach(e -> byUserid.put(e.getDingtalkUserid(), e));
        AtomicReference<String> tokenRef = new AtomicReference<>(client.legacyToken());
        Map<String, List<JsonNode>> rawByUserDay = new HashMap<>();
        int skippedUsers = 0;
        for (LocalDate w0 = start; !w0.isAfter(end); w0 = w0.plusDays(7)) {
            LocalDate w1 = w0.plusDays(6).isAfter(end) ? end : w0.plusDays(6);
            String from = w0.format(DATE_TIME);
            String to = w1.plusDays(1).atStartOfDay().minusSeconds(1).format(DATE_TIME);
            for (int i = 0; i < targets.size(); i += 50) {
                List<String> chunk = targets.subList(i, Math.min(i + 50, targets.size()))
                        .stream().map(EmployeeEntity::getDingtalkUserid).toList();
                int offset = 0;
                while (true) {
                    int off = offset;
                    JsonNode resp = callWithRetry(tokenRef,
                            t -> client.listPunchResults(t, from, to, chunk, off, 50));
                    checkErrcode(resp, "/attendance/list");
                    for (JsonNode item : resp.path("recordresult")) {
                        addRaw(rawByUserDay, item);
                    }
                    if (!resp.path("hasMore").asBoolean(false)) {
                        break;
                    }
                    offset += 50;
                }
                JsonNode detail = callWithRetry(tokenRef,
                        t -> client.listPunchDetails(t, chunk, from, to));
                checkErrcode(detail, "/attendance/listrecord");
                for (JsonNode item : detail.path("recordresult")) {
                    addRaw(rawByUserDay, item);
                }
                pauseBetweenChunks();
            }
        }
        List<DayRecord> days = new ArrayList<>();
        int emptyDays = 0;
        for (Map.Entry<String, List<JsonNode>> en : rawByUserDay.entrySet()) {
            String[] parts = en.getKey().split("\\|", 2);
            EmployeeEntity e = byUserid.get(parts[0]);
            if (e == null) {
                skippedUsers++;
                continue;
            }
            DayRecord day = mergeDay(e.getId(), LocalDate.parse(parts[1]), en.getValue());
            if (day == null) {
                emptyDays++;
                continue;
            }
            days.add(day);
        }
        return new FetchOutcome(days, targets.size(), skippedUsers, emptyDays);
    }

    private void addRaw(Map<String, List<JsonNode>> rawByUserDay, JsonNode item) {
        String userid = item.path("userId").asString("");
        long workDateMs = item.path("workDate").asLong(0);
        if (userid.isBlank() || workDateMs <= 0) {
            throw new DingTalkSyncException("钉钉返回的打卡记录缺少 userId 或 workDate："
                    + truncate(item.toString(), 300));
        }
        LocalDate workDate = LocalDateTime.ofInstant(Instant.ofEpochMilli(workDateMs),
                ZoneId.systemDefault()).toLocalDate();
        rawByUserDay.computeIfAbsent(userid + "|" + workDate, k -> new ArrayList<>()).add(item);
    }

    private String punchKey(JsonNode item) {
        return item.path("userId").asString("") + "|"
                + item.path("workDate").asString("") + "|"
                + item.path("checkType").asString("") + "|"
                + item.path("planCheckTime").asString("") + "|"
                + item.path("userCheckTime").asString("");
    }

    private DayRecord mergeDay(Long employeeId, LocalDate workDate, List<JsonNode> items) {
        Map<String, JsonNode> merged = new LinkedHashMap<>();
        for (JsonNode item : items) {
            String key = punchKey(item);
            JsonNode prev = merged.get(key);
            if (prev == null || item.hasNonNull("sourceType") || item.hasNonNull("deviceId")) {
                merged.put(key, item);
            }
        }
        TreeMap<Long, LocalTime> punchesByMs = new TreeMap<>();
        String timeResult = null;
        String locationResult = null;
        String isLegal = null;
        Set<String> invalidTypes = new LinkedHashSet<>();
        List<String> invalidMsgs = new ArrayList<>();
        Map<String, Integer> sourceTypeCount = new HashMap<>();
        String deviceId = null;
        Long classId = null;
        Long groupId = null;
        Long planId = null;
        List<JsonNode> rawList = new ArrayList<>();
        for (JsonNode item : merged.values()) {
            rawList.add(item);
            String tr = item.path("timeResult").asString("");
            if (!tr.isBlank() && (timeResult == null
                    || TIME_RESULT_SEVERITY.getOrDefault(tr, 0) > TIME_RESULT_SEVERITY.getOrDefault(timeResult, 0))) {
                timeResult = tr;
            }
            String lr = item.path("locationResult").asString("");
            if (!lr.isBlank() && (locationResult == null
                    || LOCATION_SEVERITY.getOrDefault(lr, 0) > LOCATION_SEVERITY.getOrDefault(locationResult, 0))) {
                locationResult = lr;
            }
            String legal = item.path("isLegal").asString("");
            if (!legal.isBlank()) {
                isLegal = "N".equals(legal) ? "N" : isLegal == null ? "Y" : isLegal;
            }
            String invType = item.path("invalidRecordType").asString("");
            if (!invType.isBlank()) {
                invalidTypes.add(invType);
            }
            String invMsg = item.path("invalidRecordMsg").asString("");
            if (!invMsg.isBlank()) {
                invalidMsgs.add(invMsg);
            }
            String st = item.path("sourceType").asString("");
            if (!st.isBlank()) {
                sourceTypeCount.merge(st, 1, Integer::sum);
            }
            if (deviceId == null && item.hasNonNull("deviceId")) {
                deviceId = item.path("deviceId").asString(null);
            }
            if (classId == null) {
                classId = item.path("classId").asLong(0) == 0 ? null : item.path("classId").asLong();
            }
            if (groupId == null) {
                groupId = item.path("groupId").asLong(0) == 0 ? null : item.path("groupId").asLong();
            }
            if (planId == null) {
                planId = item.path("planId").asLong(0) == 0 ? null : item.path("planId").asLong();
            }
            if (invType.isBlank()) {
                long ms = item.path("userCheckTime").asLong(0);
                if (ms > 0) {
                    punchesByMs.put(ms, LocalDateTime.ofInstant(
                            Instant.ofEpochMilli(ms), ZoneId.systemDefault()).toLocalTime());
                }
            }
        }
        if (punchesByMs.isEmpty()) {
            return null;
        }
        DayRecord day = new DayRecord();
        day.employeeId = employeeId;
        day.workDate = workDate;
        day.punches = new ArrayList<>(punchesByMs.values());
        day.timeResult = timeResult;
        day.locationResult = locationResult;
        day.isLegal = isLegal;
        day.invalidRecordType = invalidTypes.isEmpty() ? null : String.join(";", invalidTypes);
        day.invalidRecordMsg = invalidMsgs.isEmpty() ? null : truncate(String.join("；", invalidMsgs), 500);
        day.sourceType = sourceTypeCount.entrySet().stream()
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        day.deviceId = deviceId;
        day.classId = classId;
        day.groupId = groupId;
        day.planId = planId;
        day.source = "DINGTALK";
        String raw = Jsons.write(rawList);
        day.rawJson = raw.length() > RAW_JSON_MAX ? raw.substring(0, RAW_JSON_MAX) + "...(truncated)" : raw;
        return day;
    }

    // ------------------------------------------------------------ 写库

    private WriteOutcome writeAll(List<DayRecord> days) {
        WriteOutcome out = new WriteOutcome();
        Set<Long> employeesWritten = new LinkedHashSet<>();
        tx.executeWithoutResult(status -> {
            int written = 0;
            for (DayRecord d : days) {
                PunchRecordEntity rec = recordMapper.selectOne(
                        new LambdaQueryWrapper<PunchRecordEntity>()
                                .eq(PunchRecordEntity::getEmployeeId, d.employeeId)
                                .eq(PunchRecordEntity::getWorkDate, d.workDate)
                                .last("LIMIT 1"));
                boolean isNew = rec == null;
                if (isNew) {
                    rec = new PunchRecordEntity();
                    rec.setEmployeeId(d.employeeId);
                    rec.setWorkDate(d.workDate);
                }
                rec.setPunches(new ArrayList<>(d.punches));
                rec.setWorkHours(PunchService.pairHours(d.punches));
                rec.setSource(d.source);
                rec.setTimeResult(d.timeResult);
                rec.setLocationResult(d.locationResult);
                rec.setIsLegal(d.isLegal);
                rec.setInvalidRecordType(d.invalidRecordType);
                rec.setInvalidRecordMsg(d.invalidRecordMsg);
                rec.setSourceType(d.sourceType);
                rec.setDeviceId(d.deviceId);
                rec.setDingtalkClassId(d.classId);
                rec.setDingtalkGroupId(d.groupId);
                rec.setDingtalkPlanId(d.planId);
                rec.setRawJson(d.rawJson);
                rec.prepareForSave();
                // 显式回写可空字段（updateById 跳 null，旧回填值不能残留）
                if (isNew) {
                    recordMapper.insert(rec);
                } else {
                    recordMapper.update(rec, new com.baomidou.mybatisplus.core.conditions.update
                            .LambdaUpdateWrapper<PunchRecordEntity>()
                            .eq(PunchRecordEntity::getId, rec.getId())
                            .set(PunchRecordEntity::getCheckIn, rec.getCheckIn())
                            .set(PunchRecordEntity::getCheckOut, rec.getCheckOut())
                            .set(PunchRecordEntity::getWorkHours, rec.getWorkHours())
                            .set(PunchRecordEntity::getSource, rec.getSource())
                            .set(PunchRecordEntity::getPunchesJson, rec.getPunchesJson())
                            .set(PunchRecordEntity::getTimeResult, rec.getTimeResult())
                            .set(PunchRecordEntity::getLocationResult, rec.getLocationResult())
                            .set(PunchRecordEntity::getIsLegal, rec.getIsLegal())
                            .set(PunchRecordEntity::getInvalidRecordType, rec.getInvalidRecordType())
                            .set(PunchRecordEntity::getInvalidRecordMsg, rec.getInvalidRecordMsg())
                            .set(PunchRecordEntity::getSourceType, rec.getSourceType())
                            .set(PunchRecordEntity::getDeviceId, rec.getDeviceId())
                            .set(PunchRecordEntity::getDingtalkClassId, rec.getDingtalkClassId())
                            .set(PunchRecordEntity::getDingtalkGroupId, rec.getDingtalkGroupId())
                            .set(PunchRecordEntity::getDingtalkPlanId, rec.getDingtalkPlanId())
                            .set(PunchRecordEntity::getRawJson, rec.getRawJson()));
                }
                if (isNew) {
                    out.newRecords++;
                } else {
                    out.updatedRecords++;
                }
                employeesWritten.add(d.employeeId);
                written++;
                if (props.getSync().isTestFailWrite() && written == 1) {
                    throw new DingTalkSyncException(
                            "测试注入：模拟写库中途失败（sync.test-fail-write=true），本次同步应整体回滚");
                }
            }
            out.employeesWritten = employeesWritten.size();
        });
        return out;
    }

    // ------------------------------------------------------------ 调用工具

    private void checkErrcode(JsonNode resp, String api) {
        if (resp == null) {
            throw new DingTalkSyncException("调用钉钉接口 " + api + " 无响应");
        }
        int errcode = resp.path("errcode").asInt(-1);
        if (errcode != 0) {
            throw new DingTalkSyncException("调用钉钉接口 " + api + " 失败（errcode=" + errcode + "）："
                    + resp.path("errmsg").asString(""));
        }
    }

    private JsonNode callWithRetry(AtomicReference<String> tokenRef, Function<String, JsonNode> call) {
        boolean tokenRefreshed = false;
        int attempts = 0;
        while (true) {
            try {
                JsonNode resp = call.apply(tokenRef.get());
                if (resp != null && TOKEN_ERRCODES.contains(resp.path("errcode").asInt(-1))
                        && !tokenRefreshed) {
                    tokenRefreshed = true;
                    log.info("钉钉 access_token 失效，重新获取后重试");
                    client.evictTokens();
                    tokenRef.set(client.legacyToken());
                    continue;
                }
                return resp;
            } catch (RuntimeException e) {
                if (++attempts > 2) {
                    throw new DingTalkSyncException("调用钉钉接口失败（已重试 2 次）：" + e.getMessage(), e);
                }
                sleepQuietly(500L * attempts);
            }
        }
    }

    private void pauseBetweenChunks() {
        long pauseMs = props.getSync().getPauseMs();
        if (pauseMs > 0) {
            sleepQuietly(pauseMs);
        }
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DingTalkSyncException("同步被中断", e);
        }
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
