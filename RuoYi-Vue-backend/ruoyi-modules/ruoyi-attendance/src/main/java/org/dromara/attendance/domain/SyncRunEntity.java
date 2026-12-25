package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;

/**
 * 钉钉考勤同步运行记录（对应表 {@code att_sync_run}，迁移自原 sync_runs）。
 * 每次手动/定时同步写一行：成功/失败、人数、新增/更新条数、失败原因、耗时、触发方式。
 * 状态 RUNNING/SUCCESS/FAILED/PARTIAL（预留，当前任一失败整单回滚不产生 PARTIAL）。
 */
@TableName("att_sync_run")
public class SyncRunEntity extends AttBaseEntity {

    private LocalDate startDate;
    private LocalDate endDate;
    /** 同步部门名快照（null=全部部门，原系统无此列，2d 补记便于排查） */
    private String deptName;
    private String status = "RUNNING";
    private Integer totalUsers = 0;
    private Integer successCount = 0;
    private Integer failCount = 0;
    private Integer newRecords = 0;
    private Integer updatedRecords = 0;
    private Integer skippedUsers = 0;
    private String errorMessage;
    private Long durationMs = 0L;
    /** MANUAL 手动同步 / SCHEDULED 定时任务 */
    private String triggeredBy;
    /** 操作人 IAM 账号 id（定时任务为空） */
    private Long operatorId;
    private String operatorName;

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public String getDeptName() { return deptName; }
    public void setDeptName(String deptName) { this.deptName = deptName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getTotalUsers() { return totalUsers; }
    public void setTotalUsers(Integer totalUsers) { this.totalUsers = totalUsers; }
    public Integer getSuccessCount() { return successCount; }
    public void setSuccessCount(Integer successCount) { this.successCount = successCount; }
    public Integer getFailCount() { return failCount; }
    public void setFailCount(Integer failCount) { this.failCount = failCount; }
    public Integer getNewRecords() { return newRecords; }
    public void setNewRecords(Integer newRecords) { this.newRecords = newRecords; }
    public Integer getUpdatedRecords() { return updatedRecords; }
    public void setUpdatedRecords(Integer updatedRecords) { this.updatedRecords = updatedRecords; }
    public Integer getSkippedUsers() { return skippedUsers; }
    public void setSkippedUsers(Integer skippedUsers) { this.skippedUsers = skippedUsers; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
    public String getTriggeredBy() { return triggeredBy; }
    public void setTriggeredBy(String triggeredBy) { this.triggeredBy = triggeredBy; }
    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
}
