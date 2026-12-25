package org.dromara.attendance.service;

import org.dromara.attendance.domain.Approval;

/**
 * 钉钉审批通知钩子（阶段 2d 接入钉钉待办/工作通知）。
 * 本阶段只留接口与空实现：审批全链路在提交/办理完成/撤销时回调，
 * 实现方内部必须吞异常只记日志，绝不影响审批主流程（原系统口径）。
 */
public interface DingTalkApprovalHook {

    /** 流程启动后（首批待办已产生）。 */
    void notifyOnFlowStarted(Approval approval);

    /** 某节点办理完成后（completedNodeCode 为刚完成的节点编码）。 */
    void notifyOnTaskDone(Approval approval, String completedNodeCode);

    /** 申请人撤销后（完成全部未完成钉钉待办）。 */
    void notifyOnCancelled(Approval approval);
}
