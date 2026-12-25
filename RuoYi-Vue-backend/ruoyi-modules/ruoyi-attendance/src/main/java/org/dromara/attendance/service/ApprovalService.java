package org.dromara.attendance.service;

import org.dromara.attendance.service.OperationLogService;
import org.dromara.attendance.mapper.ApprovalMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.FlowCommentMapper;
import org.dromara.attendance.mapper.LeaveMapper;
import org.dromara.attendance.mapper.UserMapper;
import org.dromara.attendance.mapper.WarmFlowQueryMapper;
import org.dromara.attendance.domain.Approval;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.FlowComment;
import org.dromara.attendance.domain.LeaveRecord;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.service.CurrentUser;
import org.dromara.attendance.service.ForbiddenException;
import org.dromara.attendance.mapper.FlowHisTaskRow;
import org.dromara.attendance.mapper.FlowInstanceRow;
import org.dromara.attendance.mapper.FlowTaskRow;
import org.dromara.attendance.workflow.AttendanceFlowListener;
import org.dromara.attendance.workflow.FlowAdvancedDto;
import org.dromara.attendance.workflow.FlowButtonsDto;
import org.dromara.attendance.workflow.FlowInitiatorDto;
import org.dromara.attendance.workflow.FlowStepDto;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.dromara.workflow.api.WorkflowService;
import org.dromara.workflow.api.domain.BackProcessDTO;
import org.dromara.workflow.api.domain.CompleteTaskDTO;
import org.dromara.workflow.api.domain.FlowCancelDTO;
import org.dromara.workflow.api.domain.FlowInstanceBizExtDTO;
import org.dromara.workflow.api.domain.FlowTerminationDTO;
import org.dromara.workflow.api.domain.StartProcessDTO;
import org.dromara.workflow.api.domain.TaskOperationDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 审批申请服务（RuoYi WarmFlow 2.1.1 驱动，只经 ruoyi-api 的 WorkflowService）。
 *
 * 流程：员工提交 -> startCompleteTask 启动并办理申请人（apply）节点
 * （businessId=att_approval.id，bizExt 单号 ATT-<id>）-> dept -> hr -> end；
 * 通过 completeTask；驳回 terminationTask（终局 REJECTED）；
 * 撤销 cancelProcess（CANCELLED，退回/撤销后可同 businessId 续提交）；
 * 转交/加签 taskOperation(transferTask/addSignature)；退回 backProcess。
 * 空办理人自动通过 + 自批跳过（办理人含申请人本人且非 apply 节点）保留；
 * ADMIN 代行 HR 节点带 ignore=true + handler=管理员。
 * 业务副作用（请假扣余额、补卡写回、加班转换）在 AttendanceFlowListener
 * 监听 ProcessEvent 时执行，本服务只负责建单、调引擎、按引擎状态同步 Approval。
 *
 * 申请人解析：当前登录账号 -> employeeId 关联 -> 用户名等于钉钉 userid ->
 * 本部门第一个员工；都找不到则报错（该账号未关联员工档案）。
 * 审批人校验：以指定待办任务的办理人（flow_user type 1/2/3）为准；
 * ADMIN 仅可代行 HR 角色节点。
 */
@Service
public class ApprovalService {
    private final ApprovalMapper approvalMapper;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final LeaveMapper leaveMapper;
    private final WarmFlowQueryMapper flowQueryMapper;
    private final HolidayService holidayService;
    private final PermissionService permission;
    private final FlowRuntimeService flowService;
    private final WorkflowService workflowService;
    private final OperationLogService logService;
    private final FlowCommentMapper commentMapper;
    private final DingTalkApprovalHook dingTalkHook;
    private final LeaveTypeService leaveTypeService;
    private final WorkCalendarService workCalendar;

    ApprovalService(ApprovalMapper approvalMapper, EmployeeMapper employeeMapper,
                    UserMapper userMapper, LeaveMapper leaveMapper,
                    WarmFlowQueryMapper flowQueryMapper, HolidayService holidayService,
                    PermissionService permission, FlowRuntimeService flowService,
                    WorkflowService workflowService,
                    OperationLogService logService,
                    FlowCommentMapper commentMapper,
                    DingTalkApprovalHook dingTalkHook, LeaveTypeService leaveTypeService,
                    WorkCalendarService workCalendar) {
        this.approvalMapper = approvalMapper; this.employeeMapper = employeeMapper;
        this.userMapper = userMapper; this.leaveMapper = leaveMapper;
        this.flowQueryMapper = flowQueryMapper; this.holidayService = holidayService;
        this.permission = permission; this.flowService = flowService;
        this.workflowService = workflowService;
        this.logService = logService;
        this.commentMapper = commentMapper;
        this.dingTalkHook = dingTalkHook; this.leaveTypeService = leaveTypeService;
        this.workCalendar = workCalendar;
    }

    /** 流程编码：申请类型 -> WarmFlow flowCode。 */
    public static String flowCodeOf(String type) {
        return switch (type == null ? "" : type) {
            case "LEAVE" -> "att_leave";
            case "OVERTIME" -> "att_overtime";
            case "TRIP" -> "att_trip";
            case "MAKEUP" -> "att_makeup";
            default -> throw new AttendanceBusinessException("未知的申请类型：" + type);
        };
    }

    /**
     * 流程编码（按假期子类型分流）：LEAVE 且 subType 非空时，先查 leave_types 里该子类型
     * 配的 flowCode，配了就用它，没配回落 leave-approval；其他类型与旧版一致。
     */
    public String flowCodeOf(String type, String subType) {
        if ("LEAVE".equals(type) && subType != null && !subType.isBlank()) {
            org.dromara.attendance.domain.LeaveType leaveType = leaveTypeService.findByCode(subType);
            if (leaveType != null && leaveType.getFlowCode() != null && !leaveType.getFlowCode().isBlank()) {
                return leaveType.getFlowCode();
            }
        }
        return flowCodeOf(type);
    }

    /** 校验请假子类型：LEAVE 申请的 subType 必须存在且启用。 */
    private void checkLeaveSubType(String subType) {
        org.dromara.attendance.domain.LeaveType leaveType = leaveTypeService.findByCode(subType);
        if (leaveType == null) throw new AttendanceBusinessException("假期类型不存在：" + subType);
        if (!leaveType.isEnabled()) throw new AttendanceBusinessException("假期类型已停用：" + subType);
    }

    /**
     * 加班子类型不采信客户端：按开始日期查工作日历自动判定
     * （法定节假日本日 HOLIDAY / 休息日 WEEKEND / 工作日含调休上班日 WEEKDAY）。
     * 比例是钱和调休额度，不能靠员工自己选；跨天加班按开始日判定。
     */
    private String resolveSubType(Approval input) {
        if ("OVERTIME".equals(input.getType()) && input.getStartTime() != null) {
            return workCalendar.overtimeSubType(input.getStartTime().toLocalDate());
        }
        return input.getSubType();
    }

    /** 提交申请：建 Approval（+ 请假先建 PENDING 的 LeaveRecord），启动流程实例。 */
    @Transactional
    public Approval submit(Approval input) {
        CurrentUser me = permission.me();
        if (Strs.isBlank(input.getType())) throw new AttendanceBusinessException("申请类型不能为空");
        if ("LEAVE".equals(input.getType())) checkLeaveSubType(input.getSubType());
        String flowCode = flowCodeOf(input.getType(), input.getSubType());
        if (input.getStartTime() == null || input.getEndTime() == null) {
            throw new AttendanceBusinessException("起止时间不能为空");
        }
        if (input.getEndTime().isBefore(input.getStartTime())) {
            throw new AttendanceBusinessException("结束时间不能早于开始时间");
        }
        EmployeeEntity applicant = resolveApplicant(me);
        // 发起权限：按已发布流程的发起节点配置校验（ALL 全部人 / ROLE 指定角色 / USER 指定成员）
        checkInitiatorScope(flowCode, me, applicant);

        Approval approval = new Approval();
        approval.setApplicantId(applicant.getId());
        approval.setApplicantName(applicant.getName());
        approval.setDeptId(applicant.getDeptId());
        approval.setDeptName(applicant.getDeptName());
        approval.setType(input.getType());
        approval.setSubType(resolveSubType(input));
        approval.setStartTime(input.getStartTime());
        approval.setEndTime(input.getEndTime());
        approval.setDurationHours(input.getDurationHours());
        approval.setReason(input.getReason());
        approval.setMakeupDate(input.getMakeupDate());
        approval.setPunchTime(input.getPunchTime());
        approval.setSelectedApprovers(input.getSelectedApprovers());
        approval.setStatus("PENDING");
        approval.setCurrentStep("");
        approval.setFlowCode(flowCode);
        approval.setCreateTime(LocalDateTime.now());
        approval.setUpdateTime(LocalDateTime.now());
        Db.save(approvalMapper, approval);

        // 请假先建一条 PENDING 的 LeaveRecord（关联审批单）；最终批准时监听器再变 APPROVED 并扣余额
        if ("LEAVE".equals(input.getType())) {
            LeaveRecord leave = new LeaveRecord();
            leave.setEmployeeId(applicant.getId());
            leave.setStartDate(input.getStartTime().toLocalDate());
            leave.setEndDate(input.getEndTime().toLocalDate());
            leave.setType(AttendanceFlowListener.mapSubTypeToLeaveType(input.getSubType()));
            leave.setHours(input.getDurationHours());
            leave.setStatus("PENDING");
            leave.setReason(input.getReason());
            leave.setApprovalId(approval.getId());
            Db.save(leaveMapper, leave);
            approval.setLeaveId(leave.getId());
            Db.save(approvalMapper, approval);
        }

        // 启动流程：startCompleteTask（启动 + 办理 apply 节点）
        Approval synced = startFlow(approval, input.getSelectedApprovers(), me);
        flowService.notifyCcOnSubmit(synced);
        logService.log("审批", "提交申请", "APPROVAL", String.valueOf(approval.getId()),
                "提交" + AttendanceFlowListener.typeName(input.getType()) + "申请："
                        + applicant.getName() + "（" + applicant.getDeptName() + "）",
                applicant.getDeptName());
        return synced;
    }

    /** 旧版 POST /api/leaves 的迁移入口：把一条 LeaveRecord 转成 LEAVE 审批单提交。 */
    @Transactional
    public Approval submitLeaveRecord(LeaveRecord leave) {
        if (leave.getEmployeeId() == null) throw new AttendanceBusinessException("请假员工不能为空");
        EmployeeEntity e = employeeMapper.selectById(leave.getEmployeeId());
        if (e == null) throw new AttendanceBusinessException("员工不存在：id=" + leave.getEmployeeId());
        Approval input = new Approval();
        input.setType("LEAVE");
        input.setSubType(switch (leave.getType() == null ? "" : leave.getType()) {
            case "ANNUAL" -> "ANNUAL";
            case "SICK" -> "SICK";
            case "PERSONAL" -> "PERSONAL";
            default -> "OTHER";
        });
        input.setStartTime(leave.getStartDate().atStartOfDay());
        input.setEndTime(leave.getEndDate().atTime(23, 59));
        input.setDurationHours(leave.getHours());
        input.setReason(leave.getReason());
        // 旧接口的提交人就是当前登录账号；申请人解析仍按登录账号的员工档案走，
        // 但请假员工必须是本部门员工（调用方已校验 scope）
        return submitForEmployee(input, e);
    }

    /** 与 submit 相同，但申请人指定为某员工（旧接口迁移用；当前登录人须是其本部门的人）。 */
    @Transactional
    public Approval submitForEmployee(Approval input, EmployeeEntity applicant) {
        CurrentUser me = permission.me();
        Approval approval = new Approval();
        approval.setApplicantId(applicant.getId());
        approval.setApplicantName(applicant.getName());
        approval.setDeptId(applicant.getDeptId());
        approval.setDeptName(applicant.getDeptName());
        approval.setType(input.getType());
        approval.setSubType(resolveSubType(input));
        approval.setStartTime(input.getStartTime());
        approval.setEndTime(input.getEndTime());
        approval.setDurationHours(input.getDurationHours());
        approval.setReason(input.getReason());
        approval.setMakeupDate(input.getMakeupDate());
        approval.setPunchTime(input.getPunchTime());
        approval.setSelectedApprovers(input.getSelectedApprovers());
        approval.setStatus("PENDING");
        approval.setCurrentStep("");
        // 子流程可指定目标流程编码；未指定时按类型（请假按子类型分流）取已发布流程
        approval.setFlowCode(Strs.isNotBlank(input.getFlowCode())
                ? input.getFlowCode() : flowCodeOf(input.getType(), input.getSubType()));
        approval.setCreateTime(LocalDateTime.now());
        approval.setUpdateTime(LocalDateTime.now());
        Db.save(approvalMapper, approval);

        // 只有请假才建 LeaveRecord（加班/出差/补卡不建请假单）
        if ("LEAVE".equals(input.getType())) {
            LeaveRecord leave = new LeaveRecord();
            leave.setEmployeeId(applicant.getId());
            leave.setStartDate(input.getStartTime().toLocalDate());
            leave.setEndDate(input.getEndTime().toLocalDate());
            leave.setType(AttendanceFlowListener.mapSubTypeToLeaveType(input.getSubType()));
            leave.setHours(input.getDurationHours());
            leave.setStatus("PENDING");
            leave.setReason(input.getReason());
            leave.setApprovalId(approval.getId());
            Db.save(leaveMapper, leave);
            approval.setLeaveId(leave.getId());
            Db.save(approvalMapper, approval);
        }

        Approval synced = startFlow(approval, input.getSelectedApprovers(), me);
        flowService.notifyCcOnSubmit(synced);
        return synced;
    }

    /** 批准：按当前待办任务校验审批人身份，再调引擎通过；之后空办理人/自批自动跳过。 */
    @Transactional
    public Approval approve(Long approvalId, String comment) {
        return approve(approvalId, comment, null);
    }

    /** 批准（指定任务）：并行分支下同一申请单可能有多个待办，taskId 选定其中一个。 */
    @Transactional
    public Approval approve(Long approvalId, String comment, Long taskId) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        FlowTaskRow task = currentTaskForUser(approval, me, taskId);
        FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
        if (step != null && "HANDLER".equals(step.getKind())) {
            throw new AttendanceBusinessException("当前环节是办理节点（" + step.getName() + "），请使用办理操作");
        }
        boolean adminProxy = checkStepApprover(approval, task, me);
        if ("apply".equals(task.getNodeCode())) {
            throw new AttendanceBusinessException("当前环节是申请人节点，请使用提交草稿重新提交");
        }
        // 审批意见必填：按钮配置 approveOpinionRequired=true 时必须填意见（默认不强制）
        FlowButtonsDto buttons = step != null ? step.getButtons() : null;
        if (buttons != null && Boolean.TRUE.equals(buttons.getApproveOpinionRequired())
                && Strs.isBlank(comment)) {
            throw new AttendanceBusinessException("该节点要求填写审批意见");
        }
        // 最后一步审批节点且是请假：先校验年假余额，不足则拒绝批准（流程不推进）
        if ("LEAVE".equals(approval.getType()) && flowService.isLastApproverNode(approval, task.getNodeCode())) {
            checkLeaveBalance(approval);
        }
        String completedNodeCode = task.getNodeCode();
        completeTask(task, me, comment == null ? "通过" : comment, adminProxy);
        return afterTaskDone(approval, completedNodeCode);
    }

    /** 驳回：任一步驳回即结束流程（terminationTask，终局 REJECTED）。 */
    @Transactional
    public Approval reject(Long approvalId, String comment) {
        return reject(approvalId, comment, null);
    }

    /** 驳回（指定任务）：并行分支下同一申请单可能有多个待办，taskId 选定其中一个。 */
    @Transactional
    public Approval reject(Long approvalId, String comment, Long taskId) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        FlowTaskRow task = currentTaskForUser(approval, me, taskId);
        FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
        if (step != null && "HANDLER".equals(step.getKind())) {
            throw new AttendanceBusinessException("办理节点不能驳回（" + step.getName() + "），请使用办理操作");
        }
        checkStepApprover(approval, task, me);
        if ("apply".equals(task.getNodeCode())) {
            throw new AttendanceBusinessException("申请人节点不能驳回");
        }
        String completedNodeCode = task.getNodeCode();
        // 驳回意见必填：按钮配置 rejectOpinionRequired=true 或未配置时都要求填意见
        FlowButtonsDto buttons = step != null ? step.getButtons() : null;
        boolean requireComment = buttons == null || buttons.getRejectOpinionRequired() == null
                || Boolean.TRUE.equals(buttons.getRejectOpinionRequired());
        if (requireComment && Strs.isBlank(comment)) throw new AttendanceBusinessException("驳回请填写驳回意见");
        // 驳回即终局：terminationTask 终止流程，监听器 termination 事件置 REJECTED
        if (!workflowService.terminationTask(new FlowTerminationDTO(task.getId(), comment))) {
            throw new AttendanceBusinessException("驳回失败");
        }
        Approval rejected = syncFromEngine(approval);
        dingTalkHook.notifyOnTaskDone(rejected, completedNodeCode);
        return rejected;
    }

    /** 办理：办理人节点由办理人提交业务动作，流程继续（无通过/驳回）。 */
    @Transactional
    public Approval handle(Long approvalId, String comment, Long taskId) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        FlowTaskRow task = currentTaskForUser(approval, me, taskId);
        FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
        if (step == null || !"HANDLER".equals(step.getKind())) {
            throw new AttendanceBusinessException("当前环节不是办理节点，无法办理");
        }
        boolean adminProxy = checkStepApprover(approval, task, me);
        String completedNodeCode = task.getNodeCode();
        completeTask(task, me, comment == null ? "已办理" : comment, adminProxy);
        return afterTaskDone(approval, completedNodeCode);
    }

    /** 转交：当前办理人把待办转给另一人（高级设置 allowTransfer=false 时禁止）。 */
    @Transactional
    public Map<String, Object> transfer(Long approvalId, Long taskId, Long toUserId, String comment) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        FlowTaskRow task = currentTaskForUser(approval, me, taskId);
        FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
        if (step != null && step.getAdvanced() != null
                && Boolean.FALSE.equals(step.getAdvanced().getAllowTransfer())) {
            throw new AttendanceBusinessException("该节点不允许转交");
        }
        checkStepApprover(approval, task, me);
        if (toUserId == null || userMapper.selectById(toUserId) == null) {
            throw new AttendanceBusinessException("转交目标用户不存在");
        }
        TaskOperationDTO dto = new TaskOperationDTO();
        dto.setTaskId(task.getId());
        dto.setUserId(String.valueOf(toUserId));
        dto.setMessage(comment == null ? "转交" : comment);
        boolean ok = workflowService.taskOperation(dto, "transferTask");
        if (!ok) throw new AttendanceBusinessException("转交失败");
        logService.log("审批", "转交", "APPROVAL", String.valueOf(approval.getId()),
                "转交：" + displayNameOf(me.userId()) + " → " + displayNameOf(toUserId)
                        + "（" + (comment == null ? "" : comment) + "）", approval.getDeptName());
        return detail(approvalId);
    }

    /** 加签：当前办理人增加办理人（高级设置 allowAddSign=false 时禁止；超过 addSignCap 时拒绝）。 */
    @Transactional
    public Map<String, Object> addSign(Long approvalId, Long taskId, List<Long> userIds, String comment) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        FlowTaskRow task = currentTaskForUser(approval, me, taskId);
        FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
        FlowAdvancedDto adv = step == null ? null : step.getAdvanced();
        if (adv != null && Boolean.FALSE.equals(adv.getAllowAddSign())) {
            throw new AttendanceBusinessException("该节点不允许加签");
        }
        if (userIds == null || userIds.isEmpty()) throw new AttendanceBusinessException("请选择加签人员");
        if (adv != null && adv.getAddSignCap() != null && userIds.size() > adv.getAddSignCap()) {
            throw new AttendanceBusinessException("加签人数超过上限（" + adv.getAddSignCap() + " 人）");
        }
        for (Long uid : userIds) {
            if (userMapper.selectById(uid) == null) throw new AttendanceBusinessException("加签用户不存在：id=" + uid);
        }
        checkStepApprover(approval, task, me);
        TaskOperationDTO dto = new TaskOperationDTO();
        dto.setTaskId(task.getId());
        dto.setUserIds(userIds.stream().map(String::valueOf).toList());
        dto.setMessage(comment == null ? "加签" : comment);
        boolean ok = workflowService.taskOperation(dto, "addSignature");
        if (!ok) throw new AttendanceBusinessException("加签失败");
        logService.log("审批", "加签", "APPROVAL", String.valueOf(approval.getId()),
                "加签：" + displayNameOf(me.userId()) + " 增加 "
                        + userIds.stream().map(this::displayNameOf).toList(),
                approval.getDeptName());
        return detail(approvalId);
    }

    /** 退回：当前办理人把申请退回指定节点重走（未指定则退回上一环节；高级设置 allowReturn=false 时禁止）。 */
    @Transactional
    public Map<String, Object> returnToNode(Long approvalId, Long taskId, String targetNodeCode, String comment) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        FlowTaskRow task = currentTaskForUser(approval, me, taskId);
        FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
        if (step != null && step.getAdvanced() != null
                && Boolean.FALSE.equals(step.getAdvanced().getAllowReturn())) {
            throw new AttendanceBusinessException("该节点不允许退回");
        }
        checkStepApprover(approval, task, me);
        if (Strs.isBlank(comment)) throw new AttendanceBusinessException("退回请填写意见");
        String target = Strs.isBlank(targetNodeCode)
                ? previousNodeCode(approval, task.getNodeCode())
                : flowService.resolveNodeCode(approval, targetNodeCode);
        if (target == null) throw new AttendanceBusinessException("没有可退回的上一环节");
        BackProcessDTO dto = new BackProcessDTO();
        dto.setTaskId(task.getId());
        dto.setNodeCode(target);
        dto.setMessage(comment);
        if (!workflowService.backProcess(dto)) throw new AttendanceBusinessException("退回失败");
        Approval updated = syncFromEngine(approval);
        advanceAutoSkip(updated);
        updated = syncFromEngine(updated);
        logService.log("审批", "退回", "APPROVAL", String.valueOf(approval.getId()),
                "退回节点：" + (step == null ? task.getNodeCode() : step.getName()) + " → " + target
                        + "（" + comment + "）", approval.getDeptName());
        return detail(approvalId);
    }

    /** 评论：申请人/办理人在申请单上留言（当前节点高级设置 allowComment=false 时禁止）。 */
    @Transactional
    public Map<String, Object> addComment(Long approvalId, String comment) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        assertVisible(approval, me);
        FlowTaskRow cur = currentTask(approval);
        if (cur != null) {
            FlowStepDto step = flowService.findStepByNodeCode(approval, cur.getNodeCode());
            if (step != null && step.getAdvanced() != null
                    && Boolean.FALSE.equals(step.getAdvanced().getAllowComment())) {
                throw new AttendanceBusinessException("该节点不允许评论");
            }
        }
        if (Strs.isBlank(comment)) throw new AttendanceBusinessException("评论内容不能为空");
        FlowComment c = new FlowComment();
        c.setApprovalId(approval.getId());
        c.setUserId(me.userId());
        c.setUserName(Strs.isBlank(me.displayName()) ? me.username() : me.displayName());
        c.setContent(comment.trim());
        commentMapper.insert(c);
        return detail(approvalId);
    }

    /** 存草稿：只建申请单（+ 请假建 PENDING 请假单），不启动流程实例。 */
    @Transactional
    public Approval saveDraft(Approval input) {
        CurrentUser me = permission.me();
        if (Strs.isBlank(input.getType())) throw new AttendanceBusinessException("申请类型不能为空");
        EmployeeEntity applicant = resolveApplicant(me);
        Approval approval = new Approval();
        approval.setApplicantId(applicant.getId());
        approval.setApplicantName(applicant.getName());
        approval.setDeptId(applicant.getDeptId());
        approval.setDeptName(applicant.getDeptName());
        approval.setType(input.getType());
        approval.setSubType(resolveSubType(input));
        approval.setStartTime(input.getStartTime());
        approval.setEndTime(input.getEndTime());
        approval.setDurationHours(input.getDurationHours());
        approval.setReason(input.getReason());
        approval.setMakeupDate(input.getMakeupDate());
        approval.setPunchTime(input.getPunchTime());
        approval.setSelectedApprovers(input.getSelectedApprovers());
        approval.setStatus("DRAFT");
        approval.setCurrentStep("");
        approval.setFlowCode(flowCodeOf(input.getType(), input.getSubType()));
        approval.setCreateTime(LocalDateTime.now());
        approval.setUpdateTime(LocalDateTime.now());
        Db.save(approvalMapper, approval);
        if ("LEAVE".equals(input.getType()) && input.getStartTime() != null && input.getEndTime() != null) {
            LeaveRecord leave = new LeaveRecord();
            leave.setEmployeeId(applicant.getId());
            leave.setStartDate(input.getStartTime().toLocalDate());
            leave.setEndDate(input.getEndTime().toLocalDate());
            leave.setType(AttendanceFlowListener.mapSubTypeToLeaveType(input.getSubType()));
            leave.setHours(input.getDurationHours());
            leave.setStatus("PENDING");
            leave.setReason(input.getReason());
            leave.setApprovalId(approval.getId());
            Db.save(leaveMapper, leave);
            approval.setLeaveId(leave.getId());
            Db.save(approvalMapper, approval);
        }
        return approval;
    }

    /** 提交草稿/退回续提交：startCompleteTask（已有实例时同 businessId 续提交）。 */
    @Transactional
    public Approval submitDraft(Long approvalId) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        EmployeeEntity applicant = resolveApplicant(me);
        if (!applicant.getId().equals(approval.getApplicantId())) {
            throw new ForbiddenException("只有申请人本人可以提交草稿");
        }
        // 草稿首次提交，或退回申请人（currentStep=apply）后修改续提交（同 businessId）
        boolean draft = "DRAFT".equals(approval.getStatus());
        boolean returnedToApply = "apply".equals(approval.getCurrentStep())
                && approval.getStatus() != null && approval.getStatus().startsWith("PENDING");
        if (!draft && !returnedToApply) {
            throw new AttendanceBusinessException("该申请单不是草稿或已退回状态");
        }
        // 草稿提交时按当前日历重判加班子类型（存草稿后日历可能改过）
        if ("OVERTIME".equals(approval.getType()) && approval.getStartTime() != null) {
            approval.setSubType(workCalendar.overtimeSubType(approval.getStartTime().toLocalDate()));
        }
        String flowCode = approval.getFlowCode();
        checkInitiatorScope(flowCode, me, applicant);
        Approval synced = startFlow(approval, approval.getSelectedApprovers(), me);
        flowService.notifyCcOnSubmit(synced);
        logService.log("审批", "提交申请", "APPROVAL", String.valueOf(approval.getId()),
                "提交" + AttendanceFlowListener.typeName(approval.getType()) + "申请（草稿提交）："
                        + applicant.getName() + "（" + applicant.getDeptName() + "）",
                applicant.getDeptName());
        return synced;
    }

    /** 最近一个已完成的不同节点的编码（退回未指定目标时用）。 */
    private String previousNodeCode(Approval approval, String currentNodeCode) {
        if (approval.getFlowInstanceId() == null) return null;
        List<FlowHisTaskRow> history = flowQueryMapper.findHistoryByInstanceId(approval.getFlowInstanceId());
        for (int i = history.size() - 1; i >= 0; i--) {
            FlowHisTaskRow h = history.get(i);
            if (h.getNodeCode() != null && !h.getNodeCode().equals(currentNodeCode)) return h.getNodeCode();
        }
        return null;
    }

    private String displayNameOf(Long userId) {
        if (userId == null) return "";
        User u = userMapper.selectById(userId);
        if (u == null) return String.valueOf(userId);
        return Strs.isBlank(u.getDisplayName()) ? u.getUsername() : u.getDisplayName();
    }

    /** 发起权限校验：ALL 全部人 / ROLE 指定角色 / USER 指定成员（未配置时不限）。 */
    private void checkInitiatorScope(String flowCode, CurrentUser me, EmployeeEntity applicant) {
        FlowInitiatorDto cfg = flowService.initiatorConfigOf(flowCode);
        if (cfg == null || Strs.isBlank(cfg.getSubmitScope()) || "ALL".equals(cfg.getSubmitScope())) return;
        if ("ROLE".equals(cfg.getSubmitScope())) {
            if (cfg.getSubmitRoles() == null || cfg.getSubmitRoles().isEmpty()) return;
            if (me.role() == null || !cfg.getSubmitRoles().contains(me.role().name())) {
                throw new ForbiddenException("该流程仅限指定角色发起");
            }
            return;
        }
        if ("USER".equals(cfg.getSubmitScope())) {
            if (cfg.getSubmitUserIds() == null || cfg.getSubmitUserIds().isEmpty()) return;
            if (!cfg.getSubmitUserIds().contains(me.userId())) {
                throw new ForbiddenException("该流程仅限指定成员发起");
            }
        }
    }

    /** 撤销：仅申请人本人在待审批时可撤销（cancelProcess，终局 CANCELLED）。 */
    @Transactional
    public Approval cancel(Long approvalId) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        EmployeeEntity applicant = resolveApplicant(me);
        if (!applicant.getId().equals(approval.getApplicantId())) {
            throw new ForbiddenException("只有申请人本人可以撤销");
        }
        // 收回配置：当前待办节点的高级设置 allowRecall=false 时不允许撤回（默认允许）
        FlowTaskRow cur = currentTask(approval);
        if (cur != null) {
            FlowStepDto curStep = flowService.findStepByNodeCode(approval, cur.getNodeCode());
            if (curStep != null && curStep.getAdvanced() != null
                    && Boolean.FALSE.equals(curStep.getAdvanced().getAllowRecall())) {
                throw new AttendanceBusinessException("该流程不允许撤回申请");
            }
        }
        if ("APPROVED".equals(approval.getStatus()) || "REJECTED".equals(approval.getStatus())
                || "CANCELLED".equals(approval.getStatus())) {
            throw new AttendanceBusinessException("该申请单已完结，无法撤销");
        }
        if (approval.getFlowInstanceId() == null) throw new AttendanceBusinessException("该申请单没有关联的流程实例");
        if (!workflowService.cancelProcess(
                new FlowCancelDTO(String.valueOf(approval.getId()), "申请人撤销"))) {
            throw new AttendanceBusinessException("撤销失败");
        }
        Approval cancelled = syncFromEngine(approval);
        // 钉钉通知：撤销后把该申请单名下未完成的待办全部置完成。
        dingTalkHook.notifyOnCancelled(cancelled);
        return cancelled;
    }

    /** 列表：mine 看自己的；pending 看等我审批的；all 看全部（HR/ADMIN；部门负责人看本部门待审批+自己的）。 */
    public Page<Approval> list(String scope, long page, long size, String month) {
        CurrentUser me = permission.me();
        LambdaQueryWrapper<Approval> qw = new LambdaQueryWrapper<>();
        // 月份筛选（YYYY-MM）：按申请的起止月份（补卡的起止时间就是补卡时间）；
        // 用月份起止边界比较，MySQL 与 H2 都适用；格式不对时忽略，不报错。
        if (month != null && month.matches("\\d{4}-\\d{2}")) {
            LocalDate first = LocalDate.parse(month + "-01");
            qw.ge(Approval::getStartTime, first.atStartOfDay());
            qw.lt(Approval::getStartTime, first.plusMonths(1).atStartOfDay());
        }
        if ("pending".equals(scope)) {
            List<FlowTaskRow> tasks = flowQueryMapper.findTodoByUser(String.valueOf(me.userId()));
            if (tasks.isEmpty()) return new Page<>(page, size);
            List<Long> instanceIds = tasks.stream().map(FlowTaskRow::getInstanceId).toList();
            qw.in(Approval::getFlowInstanceId, instanceIds);
            qw.orderByDesc(Approval::getId);
            Page<Approval> result = approvalMapper.selectPage(new Page<>(page, size), qw);
            result.getRecords().forEach(a -> { fillTaskId(a); fillStepName(a); });
            return result;
        }
        if ("all".equals(scope)) {
            if (me.isEmployee()) {
                // 普通员工看全部：降级为只看自己的
                qw.eq(Approval::getApplicantId, resolveApplicant(me).getId());
            } else if (me.isDeptManager()) {
                // 部门负责人看全部：本部门的申请 + 自己的申请
                qw.and(w -> w.eq(Approval::getDeptName, me.department())
                        .or().eq(Approval::getApplicantId, resolveApplicant(me).getId()));
            }
            // ADMIN / HR 不加过滤
        } else {
            // mine（默认）：只看自己的
            qw.eq(Approval::getApplicantId, resolveApplicant(me).getId());
        }
        qw.orderByDesc(Approval::getId);
        Page<Approval> result = approvalMapper.selectPage(new Page<>(page, size), qw);
        result.getRecords().forEach(a -> { fillTaskId(a); fillStepName(a); });
        return result;
    }

    /** 详情：申请单 + WarmFlow 历史任务时间线。 */
    public Map<String, Object> detail(Long approvalId) {
        Approval approval = getOrThrow(approvalId);
        CurrentUser me = permission.me();
        assertVisible(approval, me);
        fillTaskId(approval);
        fillStepName(approval);
        List<Map<String, Object>> history = new ArrayList<>();
        if (approval.getFlowInstanceId() != null) {
            for (FlowHisTaskRow h : flowQueryMapper.findHistoryByInstanceId(approval.getFlowInstanceId())) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("step", nodeCodeToStep(h.getNodeCode()));
                row.put("nodeName", h.getNodeName());
                row.put("approverName", approverName(h.getApprover()));
                row.put("decision", decisionOf(h));
                row.put("cooperateType", h.getCooperateType());
                row.put("targetNodeCode", h.getTargetNodeCode());
                row.put("targetNodeName", h.getTargetNodeName());
                row.put("comment", h.getMessage());
                // flow_his_task.create_time 是任务开始时间，update_time 才是办理完成时间
                java.time.LocalDateTime decidedAt = h.getUpdateTime() != null
                        ? h.getUpdateTime() : h.getCreateTime();
                row.put("decidedAt", decidedAt == null ? null
                        : java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                        .format(decidedAt));
                history.add(row);
            }
        }
        // 审批表单的字段权限：取当前第一个待办节点的配置（无待办时为空列表=不限制）
        List<org.dromara.attendance.workflow.FlowFieldPermissionDto> fieldPermissions = List.of();
        List<Map<String, Object>> current = currentTasks(approval);
        if (!current.isEmpty() && current.get(0).get("fieldPermissions") instanceof List<?> fp) {
            @SuppressWarnings("unchecked")
            List<org.dromara.attendance.workflow.FlowFieldPermissionDto> cast =
                    (List<org.dromara.attendance.workflow.FlowFieldPermissionDto>) fp;
            fieldPermissions = cast;
        }
        return Map.of("approval", approval, "history", history, "ccNodes", flowService.ccNodesOf(approval),
                "currentTasks", current, "comments", commentsOf(approval),
                "fieldPermissions", fieldPermissions);
    }

    /** 申请单的评论列表（按时间正序）。 */
    public List<Map<String, Object>> commentsOf(Approval approval) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (approval == null || approval.getId() == null) return out;
        for (FlowComment c : commentMapper.selectList(new LambdaQueryWrapper<FlowComment>()
                .eq(FlowComment::getApprovalId, approval.getId()).orderByAsc(FlowComment::getId))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.getId());
            row.put("userId", c.getUserId());
            row.put("operatorName", c.getUserName());
            row.put("comment", c.getContent());
            row.put("createdAt", c.getCreateTime());
            out.add(row);
        }
        return out;
    }

    // ---------------- 内部辅助 ----------------

    Approval getOrThrow(Long id) {
        Approval a = approvalMapper.selectById(id);
        if (a == null) throw new AttendanceBusinessException("申请单不存在：id=" + id);
        return a;
    }

    /** 当前待办任务（一个实例同一时间只有一个待办）。 */
    FlowTaskRow currentTask(Approval approval) {
        if (approval.getFlowInstanceId() == null) return null;
        List<FlowTaskRow> tasks = flowQueryMapper.findTasksByInstanceId(approval.getFlowInstanceId());
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    /** 选取当前用户要操作的待办：taskId 指定则取该任务（须属于本申请单）；否则取属于该用户的第一个待办；都没有则取第一个待办（交由 checkStepApprover 给出明确错误，如 ADMIN 代行 HR 节点）。 */
    FlowTaskRow currentTaskForUser(Approval approval, CurrentUser me, Long taskId) {
        List<FlowTaskRow> tasks = approval.getFlowInstanceId() == null
                ? List.of() : flowQueryMapper.findTasksByInstanceId(approval.getFlowInstanceId());
        if (tasks.isEmpty()) throw new AttendanceBusinessException("该申请单当前没有待办任务");
        if (taskId != null) {
            for (FlowTaskRow t : tasks) {
                if (taskId.equals(t.getId())) return t;
            }
            throw new AttendanceBusinessException("指定的待办任务不存在或不属于该申请单：taskId=" + taskId);
        }
        String meId = String.valueOf(me.userId());
        for (FlowTaskRow t : tasks) {
            if (flowQueryMapper.findHandlersByTaskId(t.getId()).contains(meId)) return t;
        }
        return tasks.get(0);
    }

    /** 当前待办列表（前端按任务展示操作按钮）：任务 id、节点编码/名称、办理人、按钮/高级配置、字段权限。 */
    public List<Map<String, Object>> currentTasks(Approval approval) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (approval.getFlowInstanceId() == null) return out;
        for (FlowTaskRow task : flowQueryMapper.findTasksByInstanceId(approval.getFlowInstanceId())) {
            FlowStepDto step = flowService.findAnyStepByNodeCode(approval, task.getNodeCode());
            if (step == null) step = flowService.findStepByNodeCode(approval, task.getNodeCode());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("taskId", task.getId());
            row.put("nodeCode", task.getNodeCode());
            row.put("nodeName", step != null ? step.getName() : task.getNodeName());
            row.put("kind", step != null ? step.getKind() : "APPROVER");
            row.put("approvalType", step != null ? step.getApprovalType() : "MANUAL");
            List<String> handlerIds = flowQueryMapper.findHandlersByTaskId(task.getId());
            List<Map<String, Object>> handlers = new ArrayList<>();
            for (String hid : handlerIds) {
                try {
                    User u = userMapper.selectById(Long.valueOf(hid));
                    if (u != null) handlers.add(Map.of("userId", u.getId(),
                            "name", Strs.isBlank(u.getDisplayName()) ? u.getUsername() : u.getDisplayName()));
                } catch (NumberFormatException ignored) {
                }
            }
            row.put("handlers", handlers);
            row.put("flowStatus", task.getFlowStatus());
            if (step != null) {
                // 按钮/高级配置与字段权限（默认口径）：前端据此决定显示哪些操作、是否必填意见
                row.put("buttons", step.getButtons());
                row.put("advanced", step.getAdvanced());
                row.put("fieldPermissions", step.getFieldPermissions());
            }
            out.add(row);
        }
        return out;
    }

    /**
     * 启动/续提交流程：startCompleteTask（启动 + 办理 apply 节点；
     * 退回/撤销后同 businessId 再次调用即续提交）。
     * bizExt 单号 ATT-<id>、标题为申请人-类型-子类型-开始日期，供通用待办列表展示。
     */
    private Approval startFlow(Approval approval, Map<String, Long> selectedApprovers, CurrentUser me) {
        flowService.validateSelfSelect(approval.getFlowCode(), selectedApprovers);
        StartProcessDTO dto = new StartProcessDTO();
        dto.setBusinessId(String.valueOf(approval.getId()));
        dto.setFlowCode(approval.getFlowCode());
        dto.setHandler(String.valueOf(me.userId()));
        dto.setVariables(flowService.buildStartVariables(approval, selectedApprovers, me.userId()));
        FlowInstanceBizExtDTO bizExt = new FlowInstanceBizExtDTO();
        bizExt.setBusinessId(String.valueOf(approval.getId()));
        bizExt.setBusinessCode("ATT-" + approval.getId());
        bizExt.setBusinessTitle(approval.getApplicantName() + "-"
                + AttendanceFlowListener.typeName(approval.getType())
                + (Strs.isBlank(approval.getSubType()) ? "" : "-" + approval.getSubType())
                + (approval.getStartTime() == null ? ""
                        : "-" + approval.getStartTime().toLocalDate()));
        dto.setBizExt(bizExt);
        if (!workflowService.startCompleteTask(dto)) {
            throw new AttendanceBusinessException("流程启动失败：" + approval.getFlowCode());
        }
        Long instanceId = workflowService.getInstanceIdByBusinessId(String.valueOf(approval.getId()));
        if (instanceId == null) {
            FlowInstanceRow row = flowQueryMapper.findInstanceByBusinessId(String.valueOf(approval.getId()));
            instanceId = row == null ? null : row.getId();
        }
        approval.setFlowInstanceId(instanceId);
        approval.setStatus("PENDING");
        Db.save(approvalMapper, approval);
        return afterStart(approval);
    }

    /**
     * 办理通过：completeTask。ADMIN 代行 HR 节点时带 ignore=true + handler=管理员
     * （管理员不在 flow_user 办理人里，不忽略权限会被引擎拒绝）。
     */
    private void completeTask(FlowTaskRow task, CurrentUser me, String comment, boolean adminProxy) {
        CompleteTaskDTO dto = new CompleteTaskDTO();
        dto.setTaskId(task.getId());
        dto.setMessage(comment);
        dto.setHandler(String.valueOf(me.userId()));
        if (adminProxy) {
            dto.getVariables().put("ignore", true);
        }
        if (!workflowService.completeTask(dto)) {
            throw new AttendanceBusinessException("办理失败");
        }
    }

    /**
     * 空办理人自动通过 + 自批跳过（发起人合并）：循环处理当前待办里
     * 办理人为空、或办理人含申请人本人的任务（apply 节点不跳，
     * 那是退回后等申请人修改续提交的任务），直到没有可自动处理的任务。
     * 后台办理走 completeTask(taskId, message) 重载（自动 ignore 权限）。
     * 每次动作后重新读取待办；最多循环 50 次防死循环。
     */
    void advanceAutoSkip(Approval approval) {
        if (approval.getFlowInstanceId() == null) return;
        Long applicantUserId = flowService.applicantUserId(approval);
        for (int i = 0; i < 50; i++) {
            List<FlowTaskRow> tasks = flowQueryMapper.findTasksByInstanceId(approval.getFlowInstanceId());
            if (tasks.isEmpty()) return;
            boolean acted = false;
            for (FlowTaskRow task : tasks) {
                if ("apply".equals(task.getNodeCode())) continue;
                List<String> handlers = flowQueryMapper.findHandlersByTaskId(task.getId());
                if (handlers.isEmpty()) {
                    workflowService.completeTask(task.getId(), "办理人为空，自动跳过");
                    acted = true;
                    break;
                }
                if (applicantUserId != null && handlers.contains(String.valueOf(applicantUserId))
                        && flowService.autoApprovalOf(approval).isMergeInitiator()) {
                    workflowService.completeTask(task.getId(),
                            "自动审批规则：办理人含申请人本人，自动通过");
                    acted = true;
                    break;
                }
            }
            if (!acted) return;
        }
    }

    /** 启动后的收尾：空办理人/自批自动跳过 -> 同步状态 -> 钉钉待办通知。 */
    private Approval afterStart(Approval approval) {
        advanceAutoSkip(approval);
        Approval synced = syncFromEngine(approval);
        dingTalkHook.notifyOnFlowStarted(synced);
        return synced;
    }

    /** 通过/办理后的公共收尾：同步 -> 节点完成抄送 -> 自动跳过 -> 重新同步 -> 钉钉通知。 */
    private Approval afterTaskDone(Approval approval, String completedNodeCode) {
        Approval updated = syncFromEngine(approval);
        if (!"APPROVED".equals(updated.getStatus()) && !"REJECTED".equals(updated.getStatus())
                && !"CANCELLED".equals(updated.getStatus())) {
            FlowTaskRow now = currentTask(updated);
            if (now == null || !completedNodeCode.equals(now.getNodeCode())) {
                flowService.notifyCcAfterNode(updated, completedNodeCode);
            }
        }
        advanceAutoSkip(updated);
        updated = syncFromEngine(updated);
        dingTalkHook.notifyOnTaskDone(updated, completedNodeCode);
        return updated;
    }

    /** 给申请单填充当前待办任务 id（前端展示用，审批操作本身按申请单 id 调，不依赖它）。 */
    void fillTaskId(Approval approval) {
        FlowTaskRow task = currentTask(approval);
        approval.setTaskId(task == null ? null : task.getId());
    }

    /**
     * 按引擎实例状态同步 Approval。先重读申请单再同步，避免覆盖
     * AttendanceFlowListener 已写入的终态/副作用字段（leaveId 等）；
     * 监听器已置终态而引擎状态还没落终态时不降级。
     * 状态映射：finish->APPROVED、termination->REJECTED、cancel/invalid->CANCELLED、
     * back->PENDING_apply、waiting/draft/restart->PENDING_<当前待办节点>。
     */
    Approval syncFromEngine(Approval approval) {
        Approval cur = approval.getId() == null ? approval : approvalMapper.selectById(approval.getId());
        if (cur == null) cur = approval;
        FlowInstanceRow instance = cur.getFlowInstanceId() != null
                ? flowQueryMapper.findInstanceById(cur.getFlowInstanceId())
                : (cur.getId() == null ? null
                        : flowQueryMapper.findInstanceByBusinessId(String.valueOf(cur.getId())));
        if (instance == null) {
            fillTaskId(cur);
            fillStepName(cur);
            return cur;
        }
        cur.setFlowInstanceId(instance.getId());
        String flowStatus = instance.getFlowStatus() == null ? "" : instance.getFlowStatus();
        boolean curTerminal = "APPROVED".equals(cur.getStatus())
                || "REJECTED".equals(cur.getStatus()) || "CANCELLED".equals(cur.getStatus());
        boolean engineTerminal = List.of("finish", "termination", "cancel", "invalid")
                .contains(flowStatus);
        if (curTerminal && !engineTerminal) {
            // 监听器已先行置终态，不被中间状态覆盖
            fillTaskId(cur);
            fillStepName(cur);
            return cur;
        }
        switch (flowStatus) {
            case "finish" -> {
                cur.setStatus("APPROVED");
                cur.setCurrentStep("DONE");
            }
            case "termination" -> {
                cur.setStatus("REJECTED");
                cur.setCurrentStep("DONE");
            }
            case "cancel", "invalid" -> {
                cur.setStatus("CANCELLED");
                cur.setCurrentStep("DONE");
            }
            case "back" -> {
                cur.setStatus("PENDING_apply");
                cur.setCurrentStep("apply");
            }
            default -> {
                FlowTaskRow task = currentTask(cur);
                if (task != null) {
                    cur.setStatus("PENDING_" + task.getNodeCode());
                    cur.setCurrentStep(task.getNodeCode());
                } else if (Strs.isNotBlank(instance.getNodeCode())) {
                    cur.setStatus("PENDING_" + instance.getNodeCode());
                    cur.setCurrentStep(instance.getNodeCode());
                } else {
                    cur.setStatus("PENDING");
                    cur.setCurrentStep("PENDING");
                }
            }
        }
        cur.setUpdateTime(LocalDateTime.now());
        Db.save(approvalMapper, cur);
        fillTaskId(cur);
        fillStepName(cur);
        return cur;
    }

    /**
     * 校验当前登录人是不是指定待办任务的审批/办理人：以该任务的办理人（flow_user）为准。
     * 返回 true 表示 ADMIN 代行 HR 节点（办理时须带 ignore=true + handler）。
     */
    boolean checkStepApprover(Approval approval, FlowTaskRow task, CurrentUser me) {
        List<String> handlers = flowQueryMapper.findHandlersByTaskId(task.getId());
        if (handlers.contains(String.valueOf(me.userId()))) return false;
        // ADMIN 代行：仅当该节点是 HR 角色节点（与旧版“人事步骤 ADMIN 可代行”一致）
        if (me.isAdmin()) {
            FlowStepDto step = flowService.findStepByNodeCode(approval, task.getNodeCode());
            if (step != null && "ROLE".equals(step.getRuleType()) && "HR".equals(step.getRole())) {
                return true;
            }
        }
        throw new ForbiddenException("你不是当前环节的审批人");
    }

    /** 给申请单填充当前环节展示名（前端展示用）。 */
    void fillStepName(Approval approval) {
        if ("DONE".equals(approval.getCurrentStep())) {
            approval.setCurrentStepName("已完结");
            return;
        }
        // 旧版两步流程遗留的状态值
        if ("DEPT".equals(approval.getCurrentStep())) {
            approval.setCurrentStepName("部门负责人审批");
            return;
        }
        if ("HR".equals(approval.getCurrentStep())) {
            approval.setCurrentStepName("人事审批");
            return;
        }
        if (approval.getFlowInstanceId() == null) {
            approval.setCurrentStepName(approval.getCurrentStep());
            return;
        }
        FlowStepDto step = flowService.findStepByNodeCode(approval, approval.getCurrentStep());
        approval.setCurrentStepName(step != null ? step.getName() : approval.getCurrentStep());
    }

    /**
     * 最终批准前校验假期余额（仅 LEAVE 请假）：needBalance 的类型才校验，不足则拒绝批准，流程不推进。
     * 年假保持原有文案与行为（查旧 holiday_balances 的 annualRemaining）；
     * 其他类型查通用 leave_balances 的剩余。
     */
    void checkLeaveBalance(Approval approval) {
        LeaveRecord leave = null;
        if (approval.getLeaveId() != null) leave = leaveMapper.selectById(approval.getLeaveId());
        if (leave == null) {
            List<LeaveRecord> linked = leaveMapper.findByApprovalId(approval.getId());
            if (!linked.isEmpty()) leave = linked.get(0);
        }
        if (leave == null) return;
        if ("ANNUAL".equals(leave.getType())) {
            var balance = holidayService.getOrCreate(leave.getEmployeeId(), leave.getStartDate().getYear());
            if (balance.getAnnualRemaining() < leave.getHours()) {
                throw new AttendanceBusinessException("年假余额不足：剩余 " + balance.getAnnualRemaining()
                        + " 小时，本次需 " + leave.getHours() + " 小时，无法批准");
            }
            return;
        }
        org.dromara.attendance.domain.LeaveType type = leaveTypeService.findByCode(leave.getType());
        if (type == null || !type.isNeedBalance()) return;
        var balance = holidayService.getOrCreateBalance(leave.getEmployeeId(), leave.getType(),
                leave.getStartDate().getYear());
        if (balance.getRemainingHours() < leave.getHours()) {
            throw new AttendanceBusinessException("【" + type.getName() + "】余额不足：剩余 "
                    + balance.getRemainingHours() + " 小时，本次需 " + leave.getHours() + " 小时，无法批准");
        }
    }

    /** 当前登录账号对应的员工档案。 */
    EmployeeEntity resolveApplicant(CurrentUser me) {
        if (me.employeeId() != null) {
            EmployeeEntity e = employeeMapper.selectById(me.employeeId());
            if (e != null) return e;
        }
        java.util.Optional<EmployeeEntity> byUserid = employeeMapper.findByUserid(me.username());
        if (byUserid.isPresent()) return byUserid.get();
        if (Strs.isNotBlank(me.department())) {
            List<EmployeeEntity> inDept = employeeMapper.findByDeptName(me.department());
            if (!inDept.isEmpty()) return inDept.get(0);
        }
        throw new AttendanceBusinessException("当前账号未关联员工档案（employeeId/用户名/部门都匹配不到员工），无法提交申请");
    }

    /** 详情可见性：申请人本人、申请人部门负责人、HR、ADMIN、当前待办办理人（转办/加签后也可见）可见。 */
    void assertVisible(Approval approval, CurrentUser me) {
        if (me.isAdmin() || me.isHr()) return;
        if (approval.getFlowInstanceId() != null) {
            for (FlowTaskRow t : flowQueryMapper.findTasksByInstanceId(approval.getFlowInstanceId())) {
                if (flowQueryMapper.findHandlersByTaskId(t.getId())
                        .contains(String.valueOf(me.userId()))) return;
            }
        }
        EmployeeEntity applicant = resolveApplicant(me);
        if (approval.getApplicantId().equals(applicant.getId())) return;
        if (me.isDeptManager() && approval.getDeptName().equals(me.department())) return;
        throw new ForbiddenException("无权查看该申请单");
    }

    static String nodeCodeToStep(String nodeCode) {
        return switch (nodeCode == null ? "" : nodeCode) {
            case "dept" -> "DEPT";
            case "hr" -> "HR";
            case "admin" -> "ADMIN";
            case "apply" -> "APPLY";
            case "start" -> "SUBMIT";
            default -> nodeCode;
        };
    }

    /**
     * 历史任务的审批结论：apply 节点通过=SUBMITTED（提交/续提交）；
     * 退回（skipType=REJECT 或 flowStatus=back）=RETURNED；
     * 撤销归档（flowStatus=cancel）=CANCELLED；作废/终止归档=REJECTED；
     * 其余通过=APPROVED。转办/加签等协作方式见 cooperateType 字段。
     */
    static String decisionOf(FlowHisTaskRow h) {
        if ("apply".equals(h.getNodeCode()) && "PASS".equals(h.getSkipType())) return "SUBMITTED";
        if ("REJECT".equals(h.getSkipType()) || "back".equals(h.getFlowStatus())) return "RETURNED";
        if ("cancel".equals(h.getFlowStatus())) return "CANCELLED";
        if ("invalid".equals(h.getFlowStatus()) || "termination".equals(h.getFlowStatus())) {
            return "REJECTED";
        }
        if ("PASS".equals(h.getSkipType()) || "pass".equals(h.getFlowStatus())
                || "auto_pass".equals(h.getFlowStatus())) return "APPROVED";
        return h.getSkipType() == null ? "" : h.getSkipType();
    }

    /** 历史任务的 approver 是 userId 字符串，转成姓名展示。 */
    String approverName(String approver) {
        if (Strs.isBlank(approver)) return "";
        try {
            User u = userMapper.selectById(Long.valueOf(approver));
            if (u != null) return Strs.isBlank(u.getDisplayName()) ? u.getUsername() : u.getDisplayName();
        } catch (NumberFormatException ignored) {
        }
        return approver;
    }
}
