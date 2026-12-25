package org.dromara.attendance.workflow;


import java.util.List;

/**
 * 发起节点配置 —— 宜搭发起人节点：谁可以提交 + 发起人字段权限。
 * submitScope：ALL 全部成员 / ROLE 指定角色 / USER 指定成员。
 * fieldPermissions：发起人在提交表单上各字段的权限（EDIT 可编辑 / VIEW 仅查看 / HIDDEN 隐藏）。
 */
public class FlowInitiatorDto {
    private String submitScope;
    private List<String> submitRoles;
    private List<Long> submitUserIds;
    private List<FlowFieldPermissionDto> fieldPermissions;

    public String getSubmitScope() { return submitScope; }
    public FlowInitiatorDto setSubmitScope(String submitScope) { this.submitScope = submitScope; return this; }
    public List<String> getSubmitRoles() { return submitRoles; }
    public FlowInitiatorDto setSubmitRoles(List<String> submitRoles) { this.submitRoles = submitRoles; return this; }
    public List<Long> getSubmitUserIds() { return submitUserIds; }
    public FlowInitiatorDto setSubmitUserIds(List<Long> submitUserIds) { this.submitUserIds = submitUserIds; return this; }
    public List<FlowFieldPermissionDto> getFieldPermissions() { return fieldPermissions; }
    public FlowInitiatorDto setFieldPermissions(List<FlowFieldPermissionDto> fieldPermissions) { this.fieldPermissions = fieldPermissions; return this; }
}
