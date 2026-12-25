package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 加班转换记录（对应表 {@code att_overtime_conversion}，本阶段占位）。
 * 审批阶段 2c 接转换决策链写入；本阶段月报「加班转工时」列读 DECIDED 行的 workHours。
 */
@TableName("att_overtime_conversion")
public class OvertimeConversionEntity extends AttBaseEntity {

    /** att_employee.id */
    private Long employeeId;
    /** 加班审批单 id（2c 接） */
    private Long approvalId;
    /** 加班日期（月报归属月） */
    private LocalDate workDate;
    /** WEEKDAY/WEEKEND/HOLIDAY */
    private String subType;
    /** 加班小时 */
    private Double overtimeHours;
    /** 折算倍率 */
    private Double ratio;
    /** 转调休小时 */
    private Double compOffHours;
    /** 转工时小时 */
    private Double workHours;
    /** PENDING/DECIDED */
    private String status;
    /** 申请人部门 IAM id（范围判定，2c 补） */
    private Long deptId;
    /** 申请人部门名快照（2c 补） */
    private String deptName;
    /** PENDING/COMP_OFF/WORK_HOURS/SPLIT（2c 补） */
    private String mode;
    /** 决定人 IAM 账号 id，自动处理为空（2c 补） */
    private Long decidedBy;
    /** 决定时间（2c 补） */
    private LocalDateTime decidedAt;
    /** 转调休到期时间（2c 补） */
    private LocalDateTime expiresAt;

    public Long getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(Long employeeId) {
        this.employeeId = employeeId;
    }
    public Long getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(Long approvalId) {
        this.approvalId = approvalId;
    }
    public LocalDate getWorkDate() {
        return workDate;
    }

    public void setWorkDate(LocalDate workDate) {
        this.workDate = workDate;
    }
    public String getSubType() {
        return subType;
    }

    public void setSubType(String subType) {
        this.subType = subType;
    }
    public Double getOvertimeHours() {
        return overtimeHours;
    }

    public void setOvertimeHours(Double overtimeHours) {
        this.overtimeHours = overtimeHours;
    }
    public Double getRatio() {
        return ratio;
    }

    public void setRatio(Double ratio) {
        this.ratio = ratio;
    }
    public Double getCompOffHours() {
        return compOffHours;
    }

    public void setCompOffHours(Double compOffHours) {
        this.compOffHours = compOffHours;
    }
    public Double getWorkHours() {
        return workHours;
    }

    public void setWorkHours(Double workHours) {
        this.workHours = workHours;
    }
    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getDeptId() { return deptId; }
    public void setDeptId(Long deptId) { this.deptId = deptId; }
    public String getDeptName() { return deptName; }
    public void setDeptName(String deptName) { this.deptName = deptName; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    /** 决策时折算比例快照（原 ratioApplied，与 ratio 同列）。 */
    public Double getRatioApplied() { return ratio; }
    public void setRatioApplied(Double ratioApplied) { this.ratio = ratioApplied; }
    /** 加班日期（原 overtimeDate，与 workDate 同列）。 */
    public LocalDate getOvertimeDate() { return workDate; }
    public void setOvertimeDate(LocalDate overtimeDate) { this.workDate = overtimeDate; }
    public Long getDecidedBy() { return decidedBy; }
    public void setDecidedBy(Long decidedBy) { this.decidedBy = decidedBy; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(LocalDateTime decidedAt) { this.decidedAt = decidedAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
}
