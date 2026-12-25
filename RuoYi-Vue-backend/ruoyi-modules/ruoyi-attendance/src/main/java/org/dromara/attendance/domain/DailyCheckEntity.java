package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;

/**
 * 每日核对结果（对应表 {@code att_daily_check}，迁移自考勤系统 daily_check_results）。
 * 一员工一天一行，重跑复用旧行更新；status 仅 NORMAL/ABNORMAL。
 */
@TableName("att_daily_check")
public class DailyCheckEntity extends AttBaseEntity {

    /** att_employee.id */
    private Long employeeId;
    /** 核对日期 */
    private LocalDate workDate;
    /** NORMAL/ABNORMAL */
    private String status;
    /** 核对结论原因 */
    private String reason;
    /** 核对时从排班拷贝 */
    private Double scheduledHours;
    /** 逐段工时之和 */
    private Double actualHours;
    /** 各段判定明细 JSON 数组 */
    private String segmentDetailsJson;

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
    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
    public Double getScheduledHours() {
        return scheduledHours;
    }

    public void setScheduledHours(Double scheduledHours) {
        this.scheduledHours = scheduledHours;
    }
    public Double getActualHours() {
        return actualHours;
    }

    public void setActualHours(Double actualHours) {
        this.actualHours = actualHours;
    }
    public String getSegmentDetailsJson() {
        return segmentDetailsJson;
    }

    public void setSegmentDetailsJson(String segmentDetailsJson) {
        this.segmentDetailsJson = segmentDetailsJson;
    }
}
