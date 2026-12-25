package org.dromara.attendance.service;

import org.dromara.attendance.domain.Approval;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.Role;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.FlowNodeRow;
import org.dromara.attendance.mapper.FlowSkipRow;
import org.dromara.attendance.mapper.UserMapper;
import org.dromara.attendance.mapper.WarmFlowQueryMapper;
import org.dromara.attendance.workflow.FlowAdvancedDto;
import org.dromara.attendance.workflow.FlowAutoApprovalDto;
import org.dromara.attendance.workflow.FlowButtonsDto;
import org.dromara.attendance.workflow.FlowInitiatorDto;
import org.dromara.attendance.workflow.FlowStepDto;
import org.dromara.attendance.workflow.FlowTimeoutDto;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 审批流程薄运行时服务（替代已下线的自研设计器定义服务）。
 *
 * <p>流程定义改由 RuoYi WarmFlow 2.1.1 设计器维护、种子 JSON 导入发布；
 * 本服务只做运行时编排所需的最小事情：组启动变量、校验自选审批人、
 * 按已发布定义的 flow_node / flow_skip 行组瘦身 FlowStepDto、
 * 抄送站内通知，以及其余旧调用点的固定默认口径：
 * 无自动节点（isAutoKind 恒 false）、发起范围 ALL、自动审批仅发起人合并、
 * 无流程级加班转换覆盖（回落考勤组策略）、无抄送/自选节点配置。</p>
 *
 * <p>permissionFlag 口径（WarmFlow 2.x）：裸数字=userId、role:&lt;角色id&gt;、
 * dept:&lt;部门id&gt;、post:&lt;岗位id&gt;、warmFlowInitiator=申请人、
 * ${变量名}=流程变量，多值用 @@ 分隔。种子流程里部门负责人写 ${deptManager}、
 * 人事写 role:&lt;HR角色id&gt;，故启动变量必须传 deptManager。</p>
 */
@Service
public class FlowRuntimeService {

    private final WarmFlowQueryMapper flowQueryMapper;
    private final UserMapper userMapper;
    private final EmployeeMapper employeeMapper;
    private final NotificationService notificationService;

    public FlowRuntimeService(WarmFlowQueryMapper flowQueryMapper, UserMapper userMapper,
                              EmployeeMapper employeeMapper, NotificationService notificationService) {
        this.flowQueryMapper = flowQueryMapper;
        this.userMapper = userMapper;
        this.employeeMapper = employeeMapper;
        this.notificationService = notificationService;
    }

    // ---------------- 启动变量 / 自选校验 ----------------

    /**
     * 组启动变量。只传业务变量：deptManager（申请人部门负责人 userId 字符串，
     * 供 ${deptManager} 解析）、hrUserIds（人事 userId 以 @@ 拼接，供 ${hrUserIds} 解析）、
     * 自选审批人 selfSelect_&lt;nodeCode&gt;、type/subType/durationHours/durationDays 等。
     * 不传 initiator / initiatorDeptId / businessId / businessCode：
     * 那是 RuoYi 启动链注入的变量，同名会被覆盖。
     * 部门负责人取不到时不传 deptManager（该节点任务办理人为空，
     * 由 ApprovalService 的空办理人自动通过兜底）。
     */
    public Map<String, Object> buildStartVariables(Approval approval,
                                                   Map<String, Long> selectedApprovers,
                                                   Long submitterUserId) {
        Map<String, Object> variables = new LinkedHashMap<>();
        Long deptManager = deptManagerUserId(approval);
        if (deptManager != null) {
            variables.put("deptManager", String.valueOf(deptManager));
        }
        List<Long> hrIds = hrUserIds();
        if (!hrIds.isEmpty()) {
            variables.put("hrUserIds",
                    hrIds.stream().map(String::valueOf).collect(Collectors.joining("@@")));
        }
        if (selectedApprovers != null) {
            selectedApprovers.forEach((nodeCode, userId) -> {
                if (Strs.isNotBlank(nodeCode) && userId != null) {
                    variables.put("selfSelect_" + nodeCode, String.valueOf(userId));
                }
            });
        }
        variables.put("approvalId", approval.getId());
        variables.put("flowCode", approval.getFlowCode());
        variables.put("type", approval.getType());
        if (Strs.isNotBlank(approval.getSubType())) {
            variables.put("subType", approval.getSubType());
        }
        variables.put("durationHours", approval.getDurationHours());
        // 天数按 8 小时/天折算，供网关条件（如 durationDays gt 3）使用
        variables.put("durationDays", approval.getDurationHours() / 8.0);
        variables.put("applicantId", approval.getApplicantId());
        if (Strs.isNotBlank(approval.getApplicantName())) {
            variables.put("applicantName", approval.getApplicantName());
        }
        if (approval.getDeptId() != null) {
            variables.put("deptId", approval.getDeptId());
        }
        if (Strs.isNotBlank(approval.getDeptName())) {
            variables.put("deptName", approval.getDeptName());
        }
        if (approval.getStartTime() != null) {
            variables.put("startTime", approval.getStartTime().toString());
        }
        if (approval.getEndTime() != null) {
            variables.put("endTime", approval.getEndTime().toString());
        }
        if (approval.getMakeupDate() != null) {
            variables.put("makeupDate", approval.getMakeupDate().toString());
        }
        if (approval.getPunchTime() != null) {
            variables.put("punchTime", approval.getPunchTime().toString());
        }
        return variables;
    }

    /**
     * 校验发起人自选审批人：键为节点编码格式、值为存在的启用账号；
     * 已发布定义查得到时，键还必须是定义里的节点编码。
     */
    public void validateSelfSelect(String flowCode, Map<String, Long> selectedApprovers) {
        if (selectedApprovers == null || selectedApprovers.isEmpty()) {
            return;
        }
        List<FlowNodeRow> nodes = Strs.isBlank(flowCode)
                ? List.of() : flowQueryMapper.findPublishedNodes(flowCode);
        for (Map.Entry<String, Long> e : selectedApprovers.entrySet()) {
            String nodeCode = e.getKey();
            if (Strs.isBlank(nodeCode) || !nodeCode.matches("[A-Za-z0-9_\\-]+")) {
                throw new AttendanceBusinessException("自选审批人节点编码格式不正确：" + nodeCode);
            }
            if (!nodes.isEmpty()
                    && nodes.stream().noneMatch(n -> nodeCode.equals(n.getNodeCode()))) {
                throw new AttendanceBusinessException("自选审批人节点不存在于已发布流程：" + nodeCode);
            }
            Long userId = e.getValue();
            if (userId == null || userId <= 0) {
                throw new AttendanceBusinessException("自选审批人不能为空：节点 " + nodeCode);
            }
            User user = userMapper.selectById(userId);
            if (user == null || !user.isEnabled()) {
                throw new AttendanceBusinessException("自选审批人不存在或已停用：id=" + userId);
            }
        }
    }

    /** 申请人部门负责人 userId：先 sys_dept.leader，未维护时回落本部门 DEPT_MANAGER 角色账号。 */
    public Long deptManagerUserId(Approval approval) {
        Long deptId = approval.getDeptId();
        if (deptId == null && approval.getApplicantId() != null) {
            EmployeeEntity employee = employeeMapper.selectById(approval.getApplicantId());
            if (employee != null) {
                deptId = employee.getDeptId();
            }
        }
        if (deptId != null) {
            Long leader = flowQueryMapper.findDeptLeaderId(deptId);
            if (leader != null) {
                return leader;
            }
        }
        if (Strs.isNotBlank(approval.getDeptName())) {
            for (User u : userMapper.findByRoleAndDepartment(Role.DEPT_MANAGER, approval.getDeptName())) {
                if (u.isEnabled()) {
                    return u.getId();
                }
            }
        }
        return null;
    }

    /** 启用的人事账号 userId 列表。 */
    public List<Long> hrUserIds() {
        return userMapper.findByRole(Role.HR).stream()
                .filter(User::isEnabled).map(User::getId).toList();
    }

    // ---------------- 节点查询（瘦身 FlowStepDto） ----------------

    /** 已发布定义中某中间节点（nodeType=1）的瘦身步骤；不存在/非中间节点返回 null。 */
    public FlowStepDto findStepByNodeCode(Approval approval, String nodeCode) {
        FlowNodeRow node = publishedNode(approval, nodeCode);
        if (node == null || !Integer.valueOf(1).equals(node.getNodeType())) {
            return null;
        }
        return toStep(node);
    }

    /** 已发布定义中任意类型节点的瘦身步骤；不存在返回 null。 */
    public FlowStepDto findAnyStepByNodeCode(Approval approval, String nodeCode) {
        FlowNodeRow node = publishedNode(approval, nodeCode);
        return node == null ? null : toStep(node);
    }

    private FlowNodeRow publishedNode(Approval approval, String nodeCode) {
        if (approval == null || Strs.isBlank(approval.getFlowCode()) || Strs.isBlank(nodeCode)) {
            return null;
        }
        return flowQueryMapper.findPublishedNode(approval.getFlowCode(), nodeCode);
    }

    private FlowStepDto toStep(FlowNodeRow node) {
        FlowStepDto step = new FlowStepDto();
        step.setId(node.getNodeCode());
        step.setNodeCode(node.getNodeCode());
        step.setKind("APPROVER");
        step.setName(Strs.isBlank(node.getNodeName()) ? node.getNodeCode() : node.getNodeName());
        step.setApprovalType("MANUAL");
        step.setEmptyHandler("SKIP");
        step.setAllowEmptySubmit(true);
        step.setConditionMode("FIXED");
        step.setFieldPermissions(List.of());
        step.setButtons(defaultButtons());
        step.setAdvanced(defaultAdvanced());
        applyPermissionFlag(step, node);
        applyNodeRatio(step, node.getNodeRatio());
        return step;
    }

    /** permissionFlag 反解为旧 ruleType/role 口径（ADMIN 代行 HR 节点靠 role=HR 判定）。 */
    private void applyPermissionFlag(FlowStepDto step, FlowNodeRow node) {
        String flag = node.getPermissionFlag() == null ? "" : node.getPermissionFlag().trim();
        String first = flag.split("@@")[0].trim();
        if ("warmFlowInitiator".equals(first)) {
            step.setRuleType("SELF");
        } else if ("${deptManager}".equals(first)) {
            step.setRuleType("DEPT_MANAGER");
        } else if (first.startsWith("${selfSelect_") && first.endsWith("}")) {
            step.setRuleType("SELF_SELECT");
            step.setVariableName(first.substring(2, first.length() - 1));
        } else if (first.startsWith("${") && first.endsWith("}")) {
            step.setRuleType("FROM_VARIABLE");
            step.setVariableName(first.substring(2, first.length() - 1));
        } else if (first.startsWith("role:")) {
            step.setRuleType("ROLE");
            // 角色是数字 id，旧口径 role 存语义名：按节点编码映射人事/管理员节点
            step.setRole(switch (node.getNodeCode() == null ? "" : node.getNodeCode()) {
                case "hr" -> "HR";
                case "admin" -> "ADMIN";
                default -> first.substring("role:".length());
            });
        } else if (first.matches("\\d+")) {
            step.setRuleType("SPECIFIC_USER");
            List<Long> ids = new ArrayList<>();
            for (String part : flag.split("@@")) {
                if (part.trim().matches("\\d+")) {
                    ids.add(Long.valueOf(part.trim()));
                }
            }
            step.setUserIds(ids);
        } else if (Strs.isNotBlank(first)) {
            step.setRuleType("FROM_VARIABLE");
            step.setVariableName(first);
        }
    }

    /** nodeRatio：0/空=或签，100=会签，其余数字=按比例。 */
    private void applyNodeRatio(FlowStepDto step, String nodeRatio) {
        step.setMultiMode("ANY");
        if (Strs.isBlank(nodeRatio)) {
            return;
        }
        try {
            int ratio = Integer.parseInt(nodeRatio.trim());
            if (ratio >= 100) {
                step.setMultiMode("ALL");
            } else if (ratio > 0) {
                step.setMultiMode("RATIO");
                step.setRatioValue(ratio);
            }
        } catch (NumberFormatException ignored) {
            // passCount=N 等非数字口径不映射，保留或签展示
        }
    }

    private static FlowButtonsDto defaultButtons() {
        return new FlowButtonsDto()
                .setApproveOpinionRequired(false)
                .setRejectOpinionRequired(true)
                .setAllowDraft(true)
                .setAllowTransfer(true)
                .setAllowAddSign(true);
    }

    private static FlowAdvancedDto defaultAdvanced() {
        return new FlowAdvancedDto()
                .setAllowTransfer(true)
                .setAllowAddSign(true)
                .setAllowReturn(true)
                .setAllowComment(true)
                .setAllowRecall(true)
                .setTimeout(new FlowTimeoutDto().setEnabled(false));
    }

    /** 是否最后一步审批节点：已发布定义中该节点出边非空且全部指向 end。 */
    public boolean isLastApproverNode(Approval approval, String nodeCode) {
        if (approval == null || Strs.isBlank(approval.getFlowCode()) || Strs.isBlank(nodeCode)) {
            return false;
        }
        List<FlowSkipRow> skips = flowQueryMapper.findOutgoingSkips(approval.getFlowCode(), nodeCode);
        return !skips.isEmpty()
                && skips.stream().allMatch(s -> "end".equals(s.getNextNodeCode()));
    }

    /** 无自动节点：恒 false（自动节点由 WarmFlow 服务/事件节点承担，不在考勤侧模拟）。 */
    public static boolean isAutoKind(String kind) {
        return false;
    }

    /** 节点编码原样返回（设计器节点编码即运行时编码，无旧步骤 id 归一化）。 */
    public String resolveNodeCode(Approval approval, String nodeCode) {
        return nodeCode;
    }

    // ---------------- 固定默认口径 ----------------

    /** 发起范围：全部人可发起（ALL）。 */
    public FlowInitiatorDto initiatorConfigOf(String flowCode) {
        return new FlowInitiatorDto().setSubmitScope("ALL").setFieldPermissions(List.of());
    }

    /** 自动审批：仅发起人合并（办理人含申请人本人且非 apply 节点时自动通过）。 */
    public FlowAutoApprovalDto autoApprovalOf(Approval approval) {
        return new FlowAutoApprovalDto()
                .setMergeInitiator(true).setMergeAdjacent(false).setDedupe(false);
    }

    /** 无流程级加班转换覆盖：恒 null，回落考勤组策略。 */
    public String overtimeConvertModeOf(Approval approval) {
        return null;
    }

    /** 无抄送节点配置。 */
    public List<Map<String, Object>> ccNodesOf(Approval approval) {
        return List.of();
    }

    /** 无自选节点配置（自选人靠 selfSelect_&lt;nodeCode&gt; 变量约定）。 */
    public List<Map<String, Object>> selfSelectNodes(String flowCode) {
        return List.of();
    }

    /** 无自选节点配置（同上）。 */
    public List<Map<String, Object>> selfSelectNodes(Approval approval) {
        return List.of();
    }

    // ---------------- 抄送站内通知 ----------------

    /** 提交时抄送：站内通知人事 + 部门负责人（排除申请人本人）。 */
    public void notifyCcOnSubmit(Approval approval) {
        notifyCc(approval, "已提交");
    }

    /** 节点完成后抄送：站内通知人事 + 部门负责人（排除申请人本人）。 */
    public void notifyCcAfterNode(Approval approval, String completedNodeCode) {
        notifyCc(approval, "节点【" + completedNodeCode + "】已完成");
    }

    /** 流程结束时抄送：站内通知人事 + 部门负责人（排除申请人本人）。 */
    public void notifyCcAtEnd(Approval approval) {
        notifyCc(approval, "已通过");
    }

    private void notifyCc(Approval approval, String stage) {
        if (approval == null || approval.getId() == null) {
            return;
        }
        Long applicantUserId = applicantUserId(approval);
        List<Long> recipients = new ArrayList<>();
        for (Long id : hrUserIds()) {
            if (!id.equals(applicantUserId) && !recipients.contains(id)) {
                recipients.add(id);
            }
        }
        Long deptManager = deptManagerUserId(approval);
        if (deptManager != null && !deptManager.equals(applicantUserId)
                && !recipients.contains(deptManager)) {
            recipients.add(deptManager);
        }
        if (recipients.isEmpty()) {
            return;
        }
        notificationService.notifyUsers(recipients, "CC", "抄送：考勤申请" + stage,
                approval.getApplicantName() + "（" + approval.getDeptName() + "）的"
                        + approval.getType() + "申请" + stage + "，申请单 #" + approval.getId(),
                approval.getId());
    }

    /** 申请人的系统用户 id（按 employeeId 关联账号）。 */
    public Long applicantUserId(Approval approval) {
        if (approval == null || approval.getApplicantId() == null) {
            return null;
        }
        User u = userMapper.findOneByEmployeeId(approval.getApplicantId());
        return u == null ? null : u.getId();
    }
}
