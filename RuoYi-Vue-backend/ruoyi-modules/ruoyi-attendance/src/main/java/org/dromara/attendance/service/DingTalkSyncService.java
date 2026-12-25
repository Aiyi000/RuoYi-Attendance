package org.dromara.attendance.service;

import org.dromara.attendance.config.AttendanceDingTalkProperties;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.HolidayBalance;
import org.dromara.attendance.domain.LeaveRecord;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.LeaveMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 钉钉同步编排（阶段 2d 平移原 DingTalkSyncService）：状态查询、请假状态同步、
 * 年假额度推送/初始化。真实模式才调用钉钉，演示模式明确报错说明原因（原口径）。
 */
@Service
public class DingTalkSyncService {

    private final DingTalkClient client;
    private final AttendanceDingTalkProperties props;
    private final EmployeeMapper employeeMapper;
    private final LeaveMapper leaveMapper;
    private final HolidayService holidayService;

    public DingTalkSyncService(DingTalkClient client, EmployeeMapper employeeMapper,
                               LeaveMapper leaveMapper, HolidayService holidayService) {
        this.client = client;
        this.props = client.properties();
        this.employeeMapper = employeeMapper;
        this.leaveMapper = leaveMapper;
        this.holidayService = holidayService;
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mockMode", client.isMockMode());
        m.put("configured", !client.isMockMode());
        m.put("provider", client.isMockMode() ? "MOCK（演示数据）" : "DINGTALK（真实钉钉）");
        m.put("note", client.isMockMode()
                ? "演示模式：打卡同步用本地演示数据；填好 AppKey/AppSecret 并关闭演示模式后可同步真实钉钉数据。"
                : "真实模式：打卡同步调钉钉 /attendance/list + /attendance/listrecord，每天 02:00 自动同步前 3 天。");
        return m;
    }

    private void requireRealMode() {
        if (client.isMockMode()) {
            throw new AttendanceBusinessException(
                    "当前为演示模式，未调用真实钉钉接口。请填好 AppKey/AppSecret，并把演示模式设为关闭。");
        }
    }

    /**
     * 从钉钉查询请假状态并转为本地已批准请假单（getleavestatus，不返回子类型，
     * 类型统一 OTHER，小时数天×8 折算；同员工同起止同类型已存在则跳过，幂等）。
     */
    @Transactional
    public Map<String, Object> syncLeaveStatus(LocalDate start, LocalDate end) {
        requireRealMode();
        String token = client.legacyToken();
        List<String> userids = employeeMapper.selectList(null).stream()
                .map(EmployeeEntity::getDingtalkUserid)
                .filter(u -> u != null && !u.isBlank())
                .toList();
        long startMs = start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long endMs = end.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1;
        int created = 0;
        int checked = 0;
        for (int i = 0; i < userids.size(); i += 100) {
            List<String> batch = userids.subList(i, Math.min(i + 100, userids.size()));
            int offset = 0;
            while (true) {
                JsonNode resp = client.getLeaveStatus(token, batch, startMs, endMs, offset, 20);
                if (resp == null || resp.path("errcode").asInt(-1) != 0) {
                    break;
                }
                JsonNode result = resp.path("result");
                for (JsonNode item : result.path("leave_status")) {
                    checked++;
                    created += mapLeaveStatus(item);
                }
                if (!result.path("has_more").asBoolean(false)) {
                    break;
                }
                offset += 20;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", "DINGTALK");
        m.put("start", start.toString());
        m.put("end", end.toString());
        m.put("checked", checked);
        m.put("leavesCreated", created);
        return m;
    }

    private int mapLeaveStatus(JsonNode item) {
        String userid = item.path("userid").asString("");
        if (userid.isBlank()) {
            return 0;
        }
        EmployeeEntity e = employeeMapper.findByUserid(userid).orElse(null);
        if (e == null) {
            return 0;
        }
        long sMs = item.path("start_time").asLong(0);
        long eMs = item.path("end_time").asLong(0);
        if (sMs <= 0 || eMs <= 0) {
            return 0;
        }
        LocalDate begin = LocalDateTime.ofInstant(Instant.ofEpochMilli(sMs),
                ZoneId.systemDefault()).toLocalDate();
        LocalDate finish = LocalDateTime.ofInstant(Instant.ofEpochMilli(eMs),
                ZoneId.systemDefault()).toLocalDate();
        double percent = item.path("duration_percent").asDouble(0);
        double hours = "percent_day".equals(item.path("duration_unit").asString(""))
                ? percent / 100.0 * 8.0 : percent / 100.0;
        boolean exists = leaveMapper.findByEmployeeId(e.getId()).stream()
                .anyMatch(l -> "OTHER".equals(l.getType())
                        && begin.equals(l.getStartDate()) && finish.equals(l.getEndDate()));
        if (exists) {
            return 0;
        }
        LeaveRecord leave = new LeaveRecord();
        leave.setEmployeeId(e.getId());
        leave.setStartDate(begin);
        leave.setEndDate(finish);
        leave.setType("OTHER");
        leave.setHours(hours);
        leave.setStatus("APPROVED");
        leave.setReason("钉钉请假状态同步（getleavestatus，未区分请假子类型）");
        Db.save(leaveMapper, leave);
        return 1;
    }

    /**
     * 把本地剩余年假推送到钉钉（vacation/quota/update，在现有余额上加减）。
     * 推送语义为增加量，推送前请在钉钉侧确认当前余额避免误加（原口径保留警告）。
     */
    @Transactional
    public Map<String, Object> pushAnnualBalanceToDingTalk(int year) {
        requireRealMode();
        String leaveCode = props.getVacation().getAnnualLeaveCode();
        if (leaveCode == null || leaveCode.isBlank() || "YOUR_LEAVE_CODE".equals(leaveCode)) {
            throw new AttendanceBusinessException(
                    "未配置钉钉年假 leave_code：请先在钉钉用「添加假期规则」接口创建年假规则，"
                            + "拿到 leave_code 后填到配置 vacation.annual-leave-code。");
        }
        String token = client.legacyToken();
        List<EmployeeEntity> employees = employeeMapper.selectList(null).stream()
                .filter(e -> e.getDingtalkUserid() != null && !e.getDingtalkUserid().isBlank())
                .toList();
        String op = props.getOpUserid() == null || props.getOpUserid().isBlank()
                ? employees.stream().findFirst().map(EmployeeEntity::getDingtalkUserid).orElse("")
                : props.getOpUserid();
        List<Map<String, Object>> quotas = new ArrayList<>();
        for (EmployeeEntity e : employees) {
            HolidayBalance b = holidayService.getOrCreate(e.getId(), year);
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("userid", e.getDingtalkUserid());
            q.put("leave_code", leaveCode);
            q.put("quota_num_per_day", Math.round(b.getAnnualRemaining() / 8.0 * 100));
            quotas.add(q);
        }
        JsonNode resp = client.updateVacationQuota(token,
                Map.of("op_userid", op, "leave_quotas", quotas));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", "DINGTALK");
        m.put("year", year);
        m.put("pushed", quotas.size());
        m.put("dingtalkResult", resp == null ? null : resp.toString());
        return m;
    }

    /** 初始化钉钉侧假期额度（透传，请求体按文档传入）。 */
    public JsonNode initVacationQuota(Map<String, Object> body) {
        requireRealMode();
        return client.initVacationQuota(client.legacyToken(), body);
    }
}
