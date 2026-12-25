package org.dromara.attendance.service;

import org.dromara.attendance.domain.Approval;
import org.dromara.attendance.mapper.ApprovalMapper;
import org.dromara.attendance.mapper.FlowTaskRow;
import org.dromara.attendance.mapper.WarmFlowQueryMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 审批超时提醒：每 5 分钟扫全部待办任务，靠 flowInstanceId 反查 att_approval
 * 过滤出考勤单（其它业务的待办不处理），固定默认口径：
 * 任务创建满 72 小时起提醒办理人，最多 3 次、间隔约 24 小时
 * （以已发提醒通知数推算下一次提醒时点：72h + 已发次数 × 24h）。
 * AUTO_* 自动动作（自动通过/驳回/转交/跳转）不再触发——自研设计器的
 * 节点超时配置已无落点；后续如需超时升级，接 WarmFlow TIMER_BOUNDARY
 * 定时边界事件在流程定义里配置，不在这里模拟。
 * apply（申请人）节点不提醒：那是退回后等申请人修改的任务。
 */
@Service
public class FlowTimeoutChecker {

    /** 首次提醒阈值（小时）。 */
    static final long FIRST_REMIND_HOURS = 72;
    /** 最多提醒次数。 */
    static final int MAX_REMIND_COUNT = 3;
    /** 两次提醒间隔（小时，约数：5 分钟扫表粒度近似）。 */
    static final long REMIND_INTERVAL_HOURS = 24;

    private final WarmFlowQueryMapper flowQueryMapper;
    private final ApprovalMapper approvalMapper;
    private final NotificationService notificationService;
    private final OperationLogService logService;

    public FlowTimeoutChecker(WarmFlowQueryMapper flowQueryMapper, ApprovalMapper approvalMapper,
                              NotificationService notificationService,
                              OperationLogService logService) {
        this.flowQueryMapper = flowQueryMapper;
        this.approvalMapper = approvalMapper;
        this.notificationService = notificationService;
        this.logService = logService;
    }

    @Scheduled(fixedDelay = 300000)
    public void checkTimeouts() {
        List<FlowTaskRow> tasks;
        try {
            tasks = flowQueryMapper.findPendingTasks();
        } catch (Exception e) {
            return;
        }
        for (FlowTaskRow task : tasks) {
            try {
                checkOne(task);
            } catch (Exception ignored) {
                // 单个任务失败不影响其他任务
            }
        }
    }

    private void checkOne(FlowTaskRow task) {
        if (task.getId() == null || task.getInstanceId() == null
                || Strs.isBlank(task.getNodeCode()) || task.getCreateTime() == null) {
            return;
        }
        if ("apply".equals(task.getNodeCode())) return;
        Approval approval = approvalMapper.selectOne(new LambdaQueryWrapper<Approval>()
                .eq(Approval::getFlowInstanceId, task.getInstanceId()));
        if (approval == null) return;
        if ("APPROVED".equals(approval.getStatus()) || "REJECTED".equals(approval.getStatus())
                || "CANCELLED".equals(approval.getStatus()) || "DRAFT".equals(approval.getStatus())) {
            return;
        }
        long elapsedHours = Duration.between(task.getCreateTime(), LocalDateTime.now()).toHours();
        long sent = notificationService.countByTypeAndApproval(
                "TIMEOUT_REMIND", approval.getId(), "超时提醒");
        if (sent >= MAX_REMIND_COUNT) return;
        // 第 sent+1 次提醒的时点：72h + sent × 24h（约 72/96/120 小时各一次）
        long dueHours = FIRST_REMIND_HOURS + sent * REMIND_INTERVAL_HOURS;
        if (elapsedHours < dueHours) return;

        List<Long> handlerIds = flowQueryMapper.findHandlersByTaskId(task.getId()).stream()
                .map(h -> {
                    try {
                        return Long.valueOf(h);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(h -> h != null)
                .toList();
        if (handlerIds.isEmpty()) return;
        notificationService.notifyUsers(handlerIds, "TIMEOUT_REMIND", "超时提醒",
                "申请单 #" + approval.getId() + "（" + approval.getApplicantName()
                        + "）在节点【" + task.getNodeCode() + "】已等待 " + elapsedHours
                        + " 小时，请尽快处理",
                approval.getId());
        logService.log("系统", "超时处理", "APPROVAL", String.valueOf(approval.getId()),
                "节点【" + task.getNodeCode() + "】超时提醒（第 " + (sent + 1)
                        + " 次，共 " + MAX_REMIND_COUNT + " 次）",
                approval.getDeptName());
    }
}
