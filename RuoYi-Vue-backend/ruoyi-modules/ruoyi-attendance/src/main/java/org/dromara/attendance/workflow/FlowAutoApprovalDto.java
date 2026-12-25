package org.dromara.attendance.workflow;


/**
 * 自动审批规则 —— 宜搭流程属性里的自动审批开关（流程级）：
 * mergeInitiator：发起人同时是某节点审批人时，该节点自动通过（所有发起人合并）。
 * mergeAdjacent：相邻两个节点审批人相同时，后一个节点自动通过（相邻审批人合并）。
 * dedupe：同一审批人在流程中已批过一次后，后续节点自动通过（审批人自动去重）。
 */
public class FlowAutoApprovalDto {
    private boolean mergeInitiator;
    private boolean mergeAdjacent;
    private boolean dedupe;

    public boolean isMergeInitiator() { return mergeInitiator; }
    public boolean getMergeInitiator() { return mergeInitiator; }
    public FlowAutoApprovalDto setMergeInitiator(boolean mergeInitiator) { this.mergeInitiator = mergeInitiator; return this; }
    public boolean isMergeAdjacent() { return mergeAdjacent; }
    public boolean getMergeAdjacent() { return mergeAdjacent; }
    public FlowAutoApprovalDto setMergeAdjacent(boolean mergeAdjacent) { this.mergeAdjacent = mergeAdjacent; return this; }
    public boolean isDedupe() { return dedupe; }
    public boolean getDedupe() { return dedupe; }
    public FlowAutoApprovalDto setDedupe(boolean dedupe) { this.dedupe = dedupe; return this; }
}
