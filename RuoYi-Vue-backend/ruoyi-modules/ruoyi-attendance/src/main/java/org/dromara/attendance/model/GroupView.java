package org.dromara.attendance.model;

import java.util.List;

/**
 * 考勤组视图（含可见成员名单与加班策略模式）。
 *
 * <p>成员名单按当前用户数据范围过滤：部门负责人只看到本部门成员，
 * 普通员工只看到自己；memberCount 为可见口径人数。</p>
 */
public record GroupView(
        Long groupId,
        String name,
        Long deptId,
        Integer memberCount,
        List<MemberView> members,
        String convertMode
) {

    /** 组成员视图。 */
    public record MemberView(Long id, String name, Long deptId, String deptName) {
    }
}
