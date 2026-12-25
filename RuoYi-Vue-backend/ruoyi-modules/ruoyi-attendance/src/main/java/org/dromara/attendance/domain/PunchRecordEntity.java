package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 打卡记录（对应表 {@code att_punch_record}，迁移自考勤系统 attendance_records）。
 * 一员工一天一行；punchesJson 为当天全部打卡时刻 JSON 数组，是每日核对的真正输入；
 * 钉钉回填字段本阶段预留，钉钉同步阶段 2d 写入。
 */
@TableName("att_punch_record")
public class PunchRecordEntity extends AttBaseEntity {

    /** att_employee.id */
    private Long employeeId;
    /** 打卡日期 */
    private LocalDate workDate;
    /** 首卡时刻冗余 */
    private LocalTime checkIn;
    /** 末卡时刻冗余（跨夜为次日凌晨时刻） */
    private LocalTime checkOut;
    /** 打卡侧配对工时（与核对逐段工时两套口径） */
    private Double workHours;
    /** MANUAL/MOCK/DINGTALK/MAKEUP */
    private String source;
    /** 全部打卡时刻 JSON 数组 */
    private String punchesJson;
    /** 钉钉回填时间结果 */
    private String timeResult;
    /** 钉钉回填位置结果 */
    private String locationResult;
    /** 钉钉 Y/N */
    private String isLegal;
    /** 无效打卡类型 */
    private String invalidRecordType;
    /** 无效打卡说明 */
    private String invalidRecordMsg;
    /** 钉钉打卡来源类型 */
    private String sourceType;
    /** 设备 id */
    private String deviceId;
    /** 钉钉班次 id */
    private Long dingtalkClassId;
    /** 钉钉考勤组 id */
    private Long dingtalkGroupId;
    /** 钉钉排班 id */
    private Long dingtalkPlanId;
    /** 钉钉原始记录 JSON */
    private String rawJson;

    public Long getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(Long employeeId) {
        this.employeeId = employeeId;
    }
    public LocalDate getWorkDate() {
        return workDate;
    }

    public void setWorkDate(LocalDate workDate) {
        this.workDate = workDate;
    }
    public LocalTime getCheckIn() {
        return checkIn;
    }

    public void setCheckIn(LocalTime checkIn) {
        this.checkIn = checkIn;
    }
    public LocalTime getCheckOut() {
        return checkOut;
    }

    public void setCheckOut(LocalTime checkOut) {
        this.checkOut = checkOut;
    }
    public Double getWorkHours() {
        return workHours;
    }

    public void setWorkHours(Double workHours) {
        this.workHours = workHours;
    }
    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }
    public String getPunchesJson() {
        return punchesJson;
    }

    public void setPunchesJson(String punchesJson) {
        this.punchesJson = punchesJson;
    }
    public String getTimeResult() {
        return timeResult;
    }

    public void setTimeResult(String timeResult) {
        this.timeResult = timeResult;
    }
    public String getLocationResult() {
        return locationResult;
    }

    public void setLocationResult(String locationResult) {
        this.locationResult = locationResult;
    }
    public String getIsLegal() {
        return isLegal;
    }

    public void setIsLegal(String isLegal) {
        this.isLegal = isLegal;
    }
    public String getInvalidRecordType() {
        return invalidRecordType;
    }

    public void setInvalidRecordType(String invalidRecordType) {
        this.invalidRecordType = invalidRecordType;
    }
    public String getInvalidRecordMsg() {
        return invalidRecordMsg;
    }

    public void setInvalidRecordMsg(String invalidRecordMsg) {
        this.invalidRecordMsg = invalidRecordMsg;
    }
    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }
    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }
    public Long getDingtalkClassId() {
        return dingtalkClassId;
    }

    public void setDingtalkClassId(Long dingtalkClassId) {
        this.dingtalkClassId = dingtalkClassId;
    }
    public Long getDingtalkGroupId() {
        return dingtalkGroupId;
    }

    public void setDingtalkGroupId(Long dingtalkGroupId) {
        this.dingtalkGroupId = dingtalkGroupId;
    }
    public Long getDingtalkPlanId() {
        return dingtalkPlanId;
    }

    public void setDingtalkPlanId(Long dingtalkPlanId) {
        this.dingtalkPlanId = dingtalkPlanId;
    }
    public String getRawJson() {
        return rawJson;
    }

    public void setRawJson(String rawJson) {
        this.rawJson = rawJson;
    }

    /** 全部打卡时刻（解析 punchesJson；为空由首末打卡推导，原 getPunches 口径）。 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private transient List<LocalTime> punches;

    public List<LocalTime> getPunches() {
        if (punches != null) {
            return punches;
        }
        List<LocalTime> parsed = new ArrayList<>();
        if (punchesJson != null && !punchesJson.isBlank()) {
            Matcher matcher = Pattern.compile("(\\d{2}):(\\d{2})(?::(\\d{2}))?").matcher(punchesJson);
            while (matcher.find()) {
                parsed.add(LocalTime.of(Integer.parseInt(matcher.group(1)),
                        Integer.parseInt(matcher.group(2)),
                        matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3))));
            }
        } else if (checkIn != null) {
            parsed.add(checkIn);
            if (checkOut != null) {
                parsed.add(checkOut);
            }
        }
        punches = parsed;
        return punches;
    }

    public void setPunches(List<LocalTime> punches) {
        this.punches = punches;
    }

    /** 保存前同步 punchesJson 与首末打卡冗余（原 prepareForSave 口径：按传入顺序存，夜班首末不反）。 */
    public void prepareForSave() {
        List<LocalTime> list = getPunches();
        if (list == null || list.isEmpty()) {
            this.punchesJson = null;
            return;
        }
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("HH:mm:ss");
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(list.get(i).format(fmt)).append('"');
        }
        this.punchesJson = sb.append(']').toString();
        this.checkIn = list.get(0);
        this.checkOut = list.get(list.size() - 1);
    }
}
