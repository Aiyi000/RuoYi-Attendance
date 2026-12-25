package org.dromara.attendance.model;

/**
 * 部门选项（读平台 IAM 部门树，考勤侧只读展示/下拉用）。
 *
 * @param id        IAM 部门 id
 * @param parentId  父部门 id（0 为根）
 * @param deptName  部门名
 * @param sortOrder 排序
 */
public record DepartmentOptionView(Long id, Long parentId, String deptName, Integer sortOrder) {
}
