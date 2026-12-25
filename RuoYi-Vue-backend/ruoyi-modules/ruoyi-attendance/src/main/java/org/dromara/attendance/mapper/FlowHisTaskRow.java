package org.dromara.attendance.mapper;

/** 历史任务行对象（flow_his_task 直查结果，不引引擎实体）。 */
public class FlowHisTaskRow {
    private Long id;
    private Long definitionId;
    private Long instanceId;
    private Long taskId;
    private String nodeCode;
    private String nodeName;
    private Integer nodeType;
    private String targetNodeCode;
    private String targetNodeName;
    private String approver;
    private String cooperateType;
    private String collaborator;
    private String skipType;
    private String flowStatus;
    private String message;
    private java.time.LocalDateTime createTime;
    private java.time.LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDefinitionId() { return definitionId; }
    public void setDefinitionId(Long definitionId) { this.definitionId = definitionId; }
    public Long getInstanceId() { return instanceId; }
    public void setInstanceId(Long instanceId) { this.instanceId = instanceId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getNodeCode() { return nodeCode; }
    public void setNodeCode(String nodeCode) { this.nodeCode = nodeCode; }
    public String getNodeName() { return nodeName; }
    public void setNodeName(String nodeName) { this.nodeName = nodeName; }
    public Integer getNodeType() { return nodeType; }
    public void setNodeType(Integer nodeType) { this.nodeType = nodeType; }
    public String getTargetNodeCode() { return targetNodeCode; }
    public void setTargetNodeCode(String targetNodeCode) { this.targetNodeCode = targetNodeCode; }
    public String getTargetNodeName() { return targetNodeName; }
    public void setTargetNodeName(String targetNodeName) { this.targetNodeName = targetNodeName; }
    public String getApprover() { return approver; }
    public void setApprover(String approver) { this.approver = approver; }
    public String getCooperateType() { return cooperateType; }
    public void setCooperateType(String cooperateType) { this.cooperateType = cooperateType; }
    public String getCollaborator() { return collaborator; }
    public void setCollaborator(String collaborator) { this.collaborator = collaborator; }
    public String getSkipType() { return skipType; }
    public void setSkipType(String skipType) { this.skipType = skipType; }
    public String getFlowStatus() { return flowStatus; }
    public void setFlowStatus(String flowStatus) { this.flowStatus = flowStatus; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public java.time.LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(java.time.LocalDateTime createTime) { this.createTime = createTime; }
    public java.time.LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(java.time.LocalDateTime updateTime) { this.updateTime = updateTime; }
}
