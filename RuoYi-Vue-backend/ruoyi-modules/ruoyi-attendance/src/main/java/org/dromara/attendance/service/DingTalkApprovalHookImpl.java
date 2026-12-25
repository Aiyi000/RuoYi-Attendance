package org.dromara.attendance.service;

import org.dromara.attendance.domain.Approval;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.UserMapper;
import org.dromara.attendance.mapper.WarmFlowQueryMapper;
import org.dromara.attendance.workflow.AttendanceFlowListener;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.dromara.attendance.mapper.FlowTaskRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 钉钉审批通知钩子真实现（阶段 2d，替换 2c 的 Noop；逻辑平移原 DingTalkApprovalHook）。
 *
 * <p>流程启动给当前环节审批人建待办；环节完成置完成旧待办、继续时给新环节建待办、
 * 完结时给申请人发 OA 工作通知；撤销完成全部待办。所有入口吞异常只记日志，
 * 通知失败绝不影响审批主流程（原口径）。已知局限同原系统：会签共用一条待办，
 * 转交/加签新增办理人不补建待办。</p>
 */
@Component
public class DingTalkApprovalHookImpl implements DingTalkApprovalHook {

    private static final Logger log = LoggerFactory.getLogger(DingTalkApprovalHookImpl.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM-dd");

    private final DingTalkNotifyService notifyService;
    private final DingTalkAuthService authService;
    private final DingTalkClient client;
    private final WarmFlowQueryMapper flowQueryMapper;
    private final UserMapper userMapper;
    private final EmployeeMapper employeeMapper;

    public DingTalkApprovalHookImpl(DingTalkNotifyService notifyService, DingTalkAuthService authService,
                                    DingTalkClient client, WarmFlowQueryMapper flowQueryMapper,
                                    UserMapper userMapper, EmployeeMapper employeeMapper) {
        this.notifyService = notifyService;
        this.authService = authService;
        this.client = client;
        this.flowQueryMapper = flowQueryMapper;
        this.userMapper = userMapper;
        this.employeeMapper = employeeMapper;
    }

    @Override
    public void notifyOnFlowStarted(Approval approval) {
        try {
            createTodosForCurrentTasks(approval);
        } catch (Exception e) {
            log.warn("钉钉待办创建失败（流程启动，申请单 {}）：{}", approval.getId(), e.getMessage());
        }
    }

    @Override
    public void notifyOnTaskDone(Approval approval, String completedNodeCode) {
        try {
            notifyService.completeApprovalTodo(approval.getId(), completedNodeCode);
            String status = approval.getStatus();
            if ("APPROVED".equals(status) || "REJECTED".equals(status) || "CANCELLED".equals(status)) {
                sendResultToApplicant(approval, status);
            } else {
                createTodosForCurrentTasks(approval);
            }
        } catch (Exception e) {
            log.warn("钉钉通知失败（环节完成，申请单 {}）：{}", approval.getId(), e.getMessage());
        }
    }

    @Override
    public void notifyOnCancelled(Approval approval) {
        try {
            notifyService.completeAllTodos(approval.getId());
        } catch (Exception e) {
            log.warn("钉钉待办清理失败（撤销，申请单 {}）：{}", approval.getId(), e.getMessage());
        }
    }

    private void createTodosForCurrentTasks(Approval approval) {
        if (approval.getFlowInstanceId() == null) {
            return;
        }
        String creatorUnionid = unionidOfEmployee(approval.getApplicantId());
        if (creatorUnionid == null) {
            log.warn("钉钉待办跳过（申请单 {}）：申请人 unionid 取不到", approval.getId());
            return;
        }
        for (FlowTaskRow task : flowQueryMapper.findTasksByInstanceId(approval.getFlowInstanceId())) {
            List<String> executorUnionIds = new ArrayList<>();
            for (String handlerId : flowQueryMapper.findHandlersByTaskId(task.getId())) {
                String unionid = unionidOfUser(parseUserId(handlerId));
                if (unionid != null && !executorUnionIds.contains(unionid)) {
                    executorUnionIds.add(unionid);
                }
            }
            if (executorUnionIds.isEmpty()) {
                continue;
            }
            notifyService.createApprovalTodo(approval.getId(), task.getNodeCode(), executorUnionIds,
                    creatorUnionid, todoSubject(approval), todoDescription(approval),
                    dueTimeMillisFor());
        }
    }

    /** 待办截止：固定配置 attendance.dingtalk.todo.due-hours（节点超时配置已无落点）。 */
    private Long dueTimeMillisFor() {
        long minutes = client.properties().getTodo().getDueHours() * 60;
        return LocalDateTime.now().plusMinutes(minutes)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void sendResultToApplicant(Approval approval, String status) {
        EmployeeEntity applicant = employeeMapper.selectById(approval.getApplicantId());
        if (applicant == null || applicant.getDingtalkUserid() == null
                || applicant.getDingtalkUserid().isBlank()) {
            return;
        }
        String statusValue = switch (status) {
            case "APPROVED" -> "已通过";
            case "REJECTED" -> "已驳回";
            default -> "已撤销";
        };
        String title = "你的" + AttendanceFlowListener.typeName(approval.getType()) + "申请" + statusValue;
        List<Map<String, String>> form = List.of(
                Map.of("key", "申请人：", "value", approval.getApplicantName()),
                Map.of("key", "类型：", "value", AttendanceFlowListener.typeName(approval.getType())),
                Map.of("key", "时间：", "value", timeText(approval)));
        notifyService.sendApprovalResult(approval.getId(), applicant.getDingtalkUserid(),
                title, form, statusValue);
    }

    private String todoSubject(Approval approval) {
        return AttendanceFlowListener.typeName(approval.getType()) + "审批："
                + approval.getApplicantName() + " " + timeText(approval);
    }

    private String todoDescription(Approval approval) {
        String reason = approval.getReason() == null ? "" : approval.getReason();
        String timePart = "MAKEUP".equals(approval.getType())
                ? "补卡：" + timeText(approval)
                : "时长：" + approval.getDurationHours() + " 小时";
        return "申请人：" + approval.getApplicantName() + "（" + approval.getDeptName() + "）"
                + "；" + timePart + "；事由：" + reason;
    }

    private String timeText(Approval approval) {
        if ("MAKEUP".equals(approval.getType())) {
            String date = approval.getMakeupDate() == null ? "" : approval.getMakeupDate().toString();
            String time = approval.getPunchTime() == null ? "" : approval.getPunchTime().toString();
            if (time.length() > 5) {
                time = time.substring(0, 5);
            }
            return (date + " " + makeupSubTypeLabel(approval.getSubType()) + " " + time).trim();
        }
        return DATE.format(approval.getStartTime()) + " 至 " + DATE.format(approval.getEndTime());
    }

    private String makeupSubTypeLabel(String subType) {
        return switch (subType == null ? "" : subType) {
            case "IN" -> "上班卡";
            case "OUT" -> "下班卡";
            default -> subType == null ? "" : subType;
        };
    }

    private String unionidOfUser(Long userId) {
        if (userId == null) {
            return null;
        }
        User user = userMapper.selectById(userId);
        if (user == null || user.getEmployeeId() == null) {
            return null;
        }
        return unionidOfEmployee(user.getEmployeeId());
    }

    private String unionidOfEmployee(Long employeeId) {
        if (employeeId == null) {
            return null;
        }
        EmployeeEntity employee = employeeMapper.selectById(employeeId);
        if (employee == null) {
            return null;
        }
        if (employee.getDingtalkUnionid() != null && !employee.getDingtalkUnionid().isBlank()) {
            return employee.getDingtalkUnionid();
        }
        String unionid = authService.getUnionidByUserid(employee.getDingtalkUserid());
        if (unionid != null) {
            employee.setDingtalkUnionid(unionid);
            Db.save(employeeMapper, employee);
        }
        return unionid;
    }

    private Long parseUserId(String handlerId) {
        try {
            return Long.parseLong(handlerId);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
