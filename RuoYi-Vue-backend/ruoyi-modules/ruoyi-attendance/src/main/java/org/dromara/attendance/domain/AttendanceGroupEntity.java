package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;

/**
 * 自定义考勤组（对应表 {@code att_group}）。
 *
 * <p>一人只在一个考勤组（员工扩展表 groupId 单值）：选进新组即自动从原组移出，
 * 移出组变为未分组。原系统的字符串 groupId（grp-xxxx）迁移后以本表雪花主键为身份。</p>
 */
@TableName("att_group")
public class AttendanceGroupEntity extends AttBaseEntity {

    /** 考勤组名（唯一，Service 校验） */
    private String name;
    /** 建组来源部门（整部门建组时记，纯备注口径） */
    private Long deptId;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
    public Long getDeptId() {
        return deptId;
    }

    public void setDeptId(Long deptId) {
        this.deptId = deptId;
    }
}
