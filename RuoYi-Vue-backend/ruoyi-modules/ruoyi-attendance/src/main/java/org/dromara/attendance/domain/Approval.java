package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 审批申请单（请假/加班/出差/补卡共用，WarmFlow 驱动；移植自原考勤系统 approvals）。对应表 att_approval。 */
@TableName("att_approval")
public class Approval extends AttBaseEntity {

    /** 申请人 att_employee.id */
    private Long applicantId;
    /** 申请人姓名快照 */
    private String applicantName;
    /** 申请人部门 IAM id（范围判定） */
    private Long deptId;
    /** 申请人部门名快照 */
    private String deptName;
    /** LEAVE/OVERTIME/TRIP/MAKEUP */
    private String type;
    /** 请假=假期类型 code；加班=WEEKDAY/WEEKEND/HOLIDAY（后端判定） */
    private String subType;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    /** 时长（小时） */
    private double durationHours;
    /** 申请事由 */
    private String reason;
    /** DRAFT/PENDING/PENDING_<node>/APPROVED/REJECTED/CANCELLED */
    private String status = "PENDING";
    /** 当前节点编码/DONE */
    private String currentStep = "";
    /** 关联 att_leave_record.id */
    private Long leaveId;
    /** WarmFlow flow_instance.id */
    private Long flowInstanceId;
    /** 流程编码 */
    private String flowCode;
    /** 补卡日期（仅 MAKEUP） */
    private LocalDate makeupDate;
    /** 补卡时间（仅 MAKEUP） */
    private LocalTime punchTime;
    /** 当前待办任务 id（非表字段） */
    @TableField(exist = false)
    private Long taskId;
    /** 当前环节展示名（非表字段） */
    @TableField(exist = false)
    private String currentStepName;
    /** 发起人自选节点选人（非表字段） */
    @TableField(exist = false)
    private java.util.Map<String, Long> selectedApprovers;

    public Long getApplicantId() { return applicantId; }
    public void setApplicantId(Long applicantId) { this.applicantId = applicantId; }
    public String getApplicantName() { return applicantName; }
    public void setApplicantName(String applicantName) { this.applicantName = applicantName; }
    public Long getDeptId() { return deptId; }
    public void setDeptId(Long deptId) { this.deptId = deptId; }
    public String getDeptName() { return deptName; }
    public void setDeptName(String deptName) { this.deptName = deptName; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getSubType() { return subType; }
    public void setSubType(String subType) { this.subType = subType; }
    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
    public LocalDateTime getEndTime() { return endTime; }
    public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
    public double getDurationHours() { return durationHours; }
    public void setDurationHours(double durationHours) { this.durationHours = durationHours; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCurrentStep() { return currentStep; }
    public void setCurrentStep(String currentStep) { this.currentStep = currentStep; }
    public Long getLeaveId() { return leaveId; }
    public void setLeaveId(Long leaveId) { this.leaveId = leaveId; }
    public Long getFlowInstanceId() { return flowInstanceId; }
    public void setFlowInstanceId(Long flowInstanceId) { this.flowInstanceId = flowInstanceId; }
    public String getFlowCode() { return flowCode; }
    public void setFlowCode(String flowCode) { this.flowCode = flowCode; }
    public LocalDate getMakeupDate() { return makeupDate; }
    public void setMakeupDate(LocalDate makeupDate) { this.makeupDate = makeupDate; }
    public LocalTime getPunchTime() { return punchTime; }
    public void setPunchTime(LocalTime punchTime) { this.punchTime = punchTime; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getCurrentStepName() { return currentStepName; }
    public void setCurrentStepName(String currentStepName) { this.currentStepName = currentStepName; }
    public java.util.Map<String, Long> getSelectedApprovers() { return selectedApprovers; }
    public void setSelectedApprovers(java.util.Map<String, Long> selectedApprovers) { this.selectedApprovers = selectedApprovers; }
}
