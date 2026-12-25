package org.dromara.attendance.workflow;


import java.util.List;

/**
 * 流程步骤 DTO（瘦身版）—— 由 FlowRuntimeService 按已发布 WarmFlow 定义的
 * flow_node 行组装，供审批页展示节点名称/按钮/高级设置默认值。
 * 自研设计器已下线：分支/消息/邮件/卡片/数据/脚本/子流程/连接器/驳回配置/
 * 条件审批人等字段已删除，kind 恒为 APPROVER，buttons/advanced 为默认配置。
 */
public class FlowStepDto {

    /** 步骤唯一标识（前端本地 id，保存时后端用于路由分支的目标解析） */
    private String id;

    /** WarmFlow 节点编码（解析已发布定义时填充；新建/编辑时由后端分配，前端忽略） */
    private String nodeCode;

    /** APPROVER / HANDLER / CC / CONDITION / PARALLEL / INCLUSIVE / ROUTE / MESSAGE / EMAIL / CARD / DATA / SCRIPT / SUBFLOW / CONNECTOR */
    private String kind;

    /** 节点名称，如 "部门负责人审批"、"人事归档"、"抄送人事"、"条件分支" */
    private String name;

    /**
     * 解析时用于合并“展开链”的分组键（多级主管 / 依次办理展开出的连续节点共享同一个键；
     * 前端忽略该字段，后端解析后合并回一个步骤）。
     */
    private String groupKey;

    // ===== 审批人 / 办理人节点字段 =====

    /**
     * 审批人规则（宜搭 11 种，见 README“流程设计器（宜搭）”）：
     *   SPECIFIC_USER —— 指定成员（userIds 只有一个）
     *   ROLE          —— 指定角色（role：ADMIN / HR / DEPT_MANAGER）
     *   DEPT_MANAGER  —— 部门主管（申请人的部门负责人；可配主管/副主管，本系统只有负责人）
     *   MULTI_LEVEL_MANAGER —— 多级主管（逐级审批，最多 20 级；本系统组织只有部门负责人→HR 两级，见 README）
     *   DIRECT_MANAGER —— 直属主管（发起人是主管本人时自动跳过；无人时自动跳过）
     *   DEPT_CONTACT  —— 指定部门接口人（本系统无接口人字段，回退为部门负责人，见 README）
     *   SELF          —— 发起人本人
     *   SELF_SELECT   —— 发起人自选（发起时由申请人选择，存入流程变量）
     *   FORM_FIELD    —— 表单内成员字段（本系统申请表单无成员字段，解析为空自动跳过，见 README）
     *   FROM_VARIABLE —— 从流程变量获取（variableName 指定变量名，脚本/数据节点可写入）
     *   THIRD_PARTY   —— 第三方服务/连接器（未接入，保存配置后跳过并记日志）
     *   ANY_ONE       —— 指定成员列表中任意一人审批即可（或签）
     *   ALL           —— 指定成员列表中全部审批（会签）
     */
    private String ruleType;

    /** 角色规则对应的角色编码 */
    private String role;

    /** 用户 id 列表（指定成员 / 任意一人 / 全部 / 抄送人） */
    private List<Long> userIds;

    /**
     * 多人审批方式（规则可能解析出多人时生效）：
     *   ANY —— 或签，任一人审批通过（WarmFlow nodeRatio 0）
     *   ALL —— 会签，全部审批通过（WarmFlow nodeRatio 100）
     *   RATIO —— 按比例通过（ratioValue，如 50 表示 50% 通过；WarmFlow nodeRatio 即该数值）
     *   COUNT —— 指定人数通过（countValue，如 2 人；WarmFlow nodeRatio 为 passCount=N）
     *   SEQUENTIAL —— 依次审批（仅 HANDLER：按 userIds 顺序一人办完再下一人；展开为节点链）
     */
    private String multiMode;

    /** 按比例通过的比例（0~100），multiMode=RATIO 时使用 */
    private Integer ratioValue;

    /** 指定人数通过的人数，multiMode=COUNT 时使用 */
    private Integer countValue;

    /** 多级主管的级数（1~20），ruleType=MULTI_LEVEL_MANAGER 时使用 */
    private Integer deptLevel;

    /** 多级主管跳过同级（本系统只有两级，该开关保存后暂不生效，见 README） */
    private Boolean deptLevelSkipSame;

    /** 从流程变量获取审批人时的变量名，ruleType=FROM_VARIABLE 时使用 */
    private String variableName;

    /** 表单内成员字段名，ruleType=FORM_FIELD 时使用（本系统申请表单无成员字段，见 README） */
    private String formField;

    /**
     * 审批方式（仅 APPROVER）：
     *   MANUAL     —— 人工审批（默认）
     *   AUTO_PASS  —— 自动通过（到达即通过，无需人工操作）
     *   AUTO_REJECT —— 自动拒绝（到达即驳回，流程结束）
     */
    private String approvalType;

    /**
     * 审批人为空时的处理（仅 APPROVER / HANDLER）：
     *   SKIP     —— 跳过该节点，流程继续（默认）
     *   TO_ADMIN —— 转交给管理员处理
     */
    private String emptyHandler;

    /** 审批人为空时是否允许提交（宜搭“审批人为空是否允许提交”；false 时发起即报错） */
    private Boolean allowEmptySubmit;

    /**
     * 条件模式（仅 APPROVER / HANDLER）：
     *   FIXED —— 固定模式（默认，节点审批人固定）
     *   CONDITION —— 条件模式（满足条件时用条件审批人，否则用默认审批人）
     *   MULTI_CONDITION —— 多条件模式（多个条件自上而下，第一个满足的生效，否则默认审批人）
     * （自研设计器已下线，条件审批人不再支持，保留字段仅为兼容旧前端结构。）
     */
    private String conditionMode;

    /** 该节点上申请表单字段的权限（EDIT 可编辑 / VIEW 仅查看 / HIDDEN 隐藏） */
    private List<FlowFieldPermissionDto> fieldPermissions;

    /** 操作按钮配置（仅 APPROVER，见 FlowButtonsDto） */
    private FlowButtonsDto buttons;

    /** 高级设置（APPROVER / HANDLER，见 FlowAdvancedDto：转交/加签/退回/评论/超时/收回） */
    private FlowAdvancedDto advanced;

    /** 抄送触发时机（仅 CC）：START 流程开始 / END 流程结束 / NODE 节点完成时（默认 NODE） */
    private String ccStage;


    public String getId() { return id; }
    public FlowStepDto setId(String id) { this.id = id; return this; }
    public String getNodeCode() { return nodeCode; }
    public FlowStepDto setNodeCode(String nodeCode) { this.nodeCode = nodeCode; return this; }
    public String getKind() { return kind; }
    public FlowStepDto setKind(String kind) { this.kind = kind; return this; }
    public String getName() { return name; }
    public FlowStepDto setName(String name) { this.name = name; return this; }
    public String getGroupKey() { return groupKey; }
    public FlowStepDto setGroupKey(String groupKey) { this.groupKey = groupKey; return this; }
    public String getRuleType() { return ruleType; }
    public FlowStepDto setRuleType(String ruleType) { this.ruleType = ruleType; return this; }
    public String getRole() { return role; }
    public FlowStepDto setRole(String role) { this.role = role; return this; }
    public List<Long> getUserIds() { return userIds; }
    public FlowStepDto setUserIds(List<Long> userIds) { this.userIds = userIds; return this; }
    public String getMultiMode() { return multiMode; }
    public FlowStepDto setMultiMode(String multiMode) { this.multiMode = multiMode; return this; }
    public Integer getRatioValue() { return ratioValue; }
    public FlowStepDto setRatioValue(Integer ratioValue) { this.ratioValue = ratioValue; return this; }
    public Integer getCountValue() { return countValue; }
    public FlowStepDto setCountValue(Integer countValue) { this.countValue = countValue; return this; }
    public Integer getDeptLevel() { return deptLevel; }
    public FlowStepDto setDeptLevel(Integer deptLevel) { this.deptLevel = deptLevel; return this; }
    public Boolean getDeptLevelSkipSame() { return deptLevelSkipSame; }
    public FlowStepDto setDeptLevelSkipSame(Boolean deptLevelSkipSame) { this.deptLevelSkipSame = deptLevelSkipSame; return this; }
    public String getVariableName() { return variableName; }
    public FlowStepDto setVariableName(String variableName) { this.variableName = variableName; return this; }
    public String getFormField() { return formField; }
    public FlowStepDto setFormField(String formField) { this.formField = formField; return this; }
    public String getApprovalType() { return approvalType; }
    public FlowStepDto setApprovalType(String approvalType) { this.approvalType = approvalType; return this; }
    public String getEmptyHandler() { return emptyHandler; }
    public FlowStepDto setEmptyHandler(String emptyHandler) { this.emptyHandler = emptyHandler; return this; }
    public Boolean getAllowEmptySubmit() { return allowEmptySubmit; }
    public FlowStepDto setAllowEmptySubmit(Boolean allowEmptySubmit) { this.allowEmptySubmit = allowEmptySubmit; return this; }
    public String getConditionMode() { return conditionMode; }
    public FlowStepDto setConditionMode(String conditionMode) { this.conditionMode = conditionMode; return this; }
    public List<FlowFieldPermissionDto> getFieldPermissions() { return fieldPermissions; }
    public FlowStepDto setFieldPermissions(List<FlowFieldPermissionDto> fieldPermissions) { this.fieldPermissions = fieldPermissions; return this; }
    public FlowButtonsDto getButtons() { return buttons; }
    public FlowStepDto setButtons(FlowButtonsDto buttons) { this.buttons = buttons; return this; }
    public FlowAdvancedDto getAdvanced() { return advanced; }
    public FlowStepDto setAdvanced(FlowAdvancedDto advanced) { this.advanced = advanced; return this; }
    public String getCcStage() { return ccStage; }
    public FlowStepDto setCcStage(String ccStage) { this.ccStage = ccStage; return this; }
}
