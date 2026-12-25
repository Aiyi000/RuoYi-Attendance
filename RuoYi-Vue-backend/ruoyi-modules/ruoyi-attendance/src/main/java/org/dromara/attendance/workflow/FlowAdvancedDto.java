package org.dromara.attendance.workflow;


/**
 * 高级设置 —— 宜搭审批/办理节点“高级设置”。
 * allowTransfer：允许转交（转交后可选择是否通知原审批人——转交接口用 notifyOriginal 参数）；
 * allowAddSign：允许加签；addSignCap：加签人数上限；
 * allowReturn：允许退回（退回目标在“跳转配置”里选节点）；
 * allowComment：允许评论（评论对审批人/办理人/抄送人可见）；
 * allowRecall：发起人提交后允许收回；
 * timeout：超时处理（见 FlowTimeoutDto）。
 */
public class FlowAdvancedDto {
    private Boolean allowTransfer;
    private Boolean allowAddSign;
    private Integer addSignCap;
    private Boolean allowReturn;
    private Boolean allowComment;
    private Boolean allowRecall;
    private FlowTimeoutDto timeout;

    public Boolean getAllowTransfer() { return allowTransfer; }
    public FlowAdvancedDto setAllowTransfer(Boolean allowTransfer) { this.allowTransfer = allowTransfer; return this; }
    public Boolean getAllowAddSign() { return allowAddSign; }
    public FlowAdvancedDto setAllowAddSign(Boolean allowAddSign) { this.allowAddSign = allowAddSign; return this; }
    public Integer getAddSignCap() { return addSignCap; }
    public FlowAdvancedDto setAddSignCap(Integer addSignCap) { this.addSignCap = addSignCap; return this; }
    public Boolean getAllowReturn() { return allowReturn; }
    public FlowAdvancedDto setAllowReturn(Boolean allowReturn) { this.allowReturn = allowReturn; return this; }
    public Boolean getAllowComment() { return allowComment; }
    public FlowAdvancedDto setAllowComment(Boolean allowComment) { this.allowComment = allowComment; return this; }
    public Boolean getAllowRecall() { return allowRecall; }
    public FlowAdvancedDto setAllowRecall(Boolean allowRecall) { this.allowRecall = allowRecall; return this; }
    public FlowTimeoutDto getTimeout() { return timeout; }
    public FlowAdvancedDto setTimeout(FlowTimeoutDto timeout) { this.timeout = timeout; return this; }
}
