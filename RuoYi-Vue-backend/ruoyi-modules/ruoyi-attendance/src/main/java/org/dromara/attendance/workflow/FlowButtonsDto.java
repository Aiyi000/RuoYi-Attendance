package org.dromara.attendance.workflow;


/**
 * 操作按钮配置 —— 宜搭审批节点“操作按钮”：审批人在审批页能点的按钮及意见必填要求。
 * approveOpinionRequired：点“同意”时意见必填（默认 true）；rejectOpinionRequired：点“拒绝”时意见必填（默认 true）。
 * allowDraft：允许保存草稿；allowTransfer：允许转交；allowAddSign：允许加签；addSignCap：加签人数上限。
 */
public class FlowButtonsDto {
    private Boolean approveOpinionRequired;
    private Boolean rejectOpinionRequired;
    private Boolean allowDraft;
    private Boolean allowTransfer;
    private Boolean allowAddSign;
    private Integer addSignCap;

    public Boolean getApproveOpinionRequired() { return approveOpinionRequired; }
    public FlowButtonsDto setApproveOpinionRequired(Boolean approveOpinionRequired) { this.approveOpinionRequired = approveOpinionRequired; return this; }
    public Boolean getRejectOpinionRequired() { return rejectOpinionRequired; }
    public FlowButtonsDto setRejectOpinionRequired(Boolean rejectOpinionRequired) { this.rejectOpinionRequired = rejectOpinionRequired; return this; }
    public Boolean getAllowDraft() { return allowDraft; }
    public FlowButtonsDto setAllowDraft(Boolean allowDraft) { this.allowDraft = allowDraft; return this; }
    public Boolean getAllowTransfer() { return allowTransfer; }
    public FlowButtonsDto setAllowTransfer(Boolean allowTransfer) { this.allowTransfer = allowTransfer; return this; }
    public Boolean getAllowAddSign() { return allowAddSign; }
    public FlowButtonsDto setAllowAddSign(Boolean allowAddSign) { this.allowAddSign = allowAddSign; return this; }
    public Integer getAddSignCap() { return addSignCap; }
    public FlowButtonsDto setAddSignCap(Integer addSignCap) { this.addSignCap = addSignCap; return this; }
}
