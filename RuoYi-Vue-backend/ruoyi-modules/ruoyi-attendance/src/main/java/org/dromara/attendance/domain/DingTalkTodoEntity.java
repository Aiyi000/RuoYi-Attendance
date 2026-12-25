package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDateTime;

/**
 * 审批单与钉钉待办映射（对应表 {@code att_dingtalk_todo}，迁移自原 dingtalk_todo）。
 * sourceId = "approval-" + 审批单 id + "-" + 节点编码，保证唯一；重复创建钉钉会报
 * task existed，故建待办前先按 sourceId 查本地映射复用。status：TODO/DONE。
 */
@TableName("att_dingtalk_todo")
public class DingTalkTodoEntity extends AttBaseEntity {

    private Long approvalId;
    private String sourceId;
    private String taskId;
    private String executorUnionid;
    private String status;
    /** 待办截止时间（节点超时配置或默认 due-hours 算出） */
    private LocalDateTime dueTime;

    public Long getApprovalId() { return approvalId; }
    public void setApprovalId(Long approvalId) { this.approvalId = approvalId; }
    public String getSourceId() { return sourceId; }
    public void setSourceId(String sourceId) { this.sourceId = sourceId; }
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    public String getExecutorUnionid() { return executorUnionid; }
    public void setExecutorUnionid(String executorUnionid) { this.executorUnionid = executorUnionid; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getDueTime() { return dueTime; }
    public void setDueTime(LocalDateTime dueTime) { this.dueTime = dueTime; }
}
