package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 考勤实体基类：在若依 {@link BaseEntity}（createDept/createBy/createTime/updateBy/updateTime）
 * 之上补雪花主键、逻辑删除与乐观锁版本（排班整月保存并发保护，保留原系统口径）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public abstract class AttBaseEntity extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 雪花主键 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 逻辑删除标记（0正常 1删除，若依口径） */
    @TableLogic(value = "0", delval = "1")
    @TableField(fill = FieldFill.INSERT)
    private String delFlag;

    /** 乐观锁版本号 */
    @Version
    @TableField(fill = FieldFill.INSERT)
    private Integer version;
}
