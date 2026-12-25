package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 请假事实记录（核对豁免与余额扣减数据源）。对应表 att_leave_record。 */
@TableName("att_leave_record")
public class LeaveRecord extends AttBaseEntity {

    private Long employeeId;
    private LocalDate startDate;
    private LocalDate endDate;
    /** 假期类型 code */
    private String type;
    private double hours;
    /** PENDING/APPROVED/REJECTED/CANCELLED */
    private String status = "PENDING";
    private String reason;
    /** 关联审批单（直建为空） */
    private Long approvalId;

    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public double getHours() { return hours; }
    public void setHours(double hours) { this.hours = hours; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Long getApprovalId() { return approvalId; }
    public void setApprovalId(Long approvalId) { this.approvalId = approvalId; }
}
