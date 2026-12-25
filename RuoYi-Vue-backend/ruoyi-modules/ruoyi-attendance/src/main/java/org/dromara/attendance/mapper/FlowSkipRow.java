package org.dromara.attendance.mapper;

/** 流程出边行对象（flow_skip 直查结果，不引引擎实体）。 */
public class FlowSkipRow {
    private Long id;
    private Long definitionId;
    private String nowNodeCode;
    private String nextNodeCode;
    private String skipType;
    private String skipName;
    private String skipCondition;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDefinitionId() { return definitionId; }
    public void setDefinitionId(Long definitionId) { this.definitionId = definitionId; }
    public String getNowNodeCode() { return nowNodeCode; }
    public void setNowNodeCode(String nowNodeCode) { this.nowNodeCode = nowNodeCode; }
    public String getNextNodeCode() { return nextNodeCode; }
    public void setNextNodeCode(String nextNodeCode) { this.nextNodeCode = nextNodeCode; }
    public String getSkipType() { return skipType; }
    public void setSkipType(String skipType) { this.skipType = skipType; }
    public String getSkipName() { return skipName; }
    public void setSkipName(String skipName) { this.skipName = skipName; }
    public String getSkipCondition() { return skipCondition; }
    public void setSkipCondition(String skipCondition) { this.skipCondition = skipCondition; }
}
