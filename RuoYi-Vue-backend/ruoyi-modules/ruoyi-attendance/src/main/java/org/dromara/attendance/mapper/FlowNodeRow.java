package org.dromara.attendance.mapper;

/** 已发布流程节点行对象（flow_node 直查结果，不引引擎实体）。 */
public class FlowNodeRow {
    private Long id;
    private Long definitionId;
    private Integer nodeType;
    private String nodeCode;
    private String nodeName;
    private String permissionFlag;
    private String nodeRatio;
    private String ext;
    private String eventType;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDefinitionId() { return definitionId; }
    public void setDefinitionId(Long definitionId) { this.definitionId = definitionId; }
    public Integer getNodeType() { return nodeType; }
    public void setNodeType(Integer nodeType) { this.nodeType = nodeType; }
    public String getNodeCode() { return nodeCode; }
    public void setNodeCode(String nodeCode) { this.nodeCode = nodeCode; }
    public String getNodeName() { return nodeName; }
    public void setNodeName(String nodeName) { this.nodeName = nodeName; }
    public String getPermissionFlag() { return permissionFlag; }
    public void setPermissionFlag(String permissionFlag) { this.permissionFlag = permissionFlag; }
    public String getNodeRatio() { return nodeRatio; }
    public void setNodeRatio(String nodeRatio) { this.nodeRatio = nodeRatio; }
    public String getExt() { return ext; }
    public void setExt(String ext) { this.ext = ext; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
}
