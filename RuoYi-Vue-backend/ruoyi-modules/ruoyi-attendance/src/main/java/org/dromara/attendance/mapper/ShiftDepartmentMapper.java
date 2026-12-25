package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.ShiftDepartmentEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 班次适用部门 Mapper。
 *
 * <p>自定义查询走 MyBatis-Plus 条件构造器（逻辑删除自动拼接）；租户条件同节假日历口径，
 * 单公司关闭多租户时 tenant_id 恒 0，启用多租户时需补（遗留事项）。</p>
 */
@Mapper
public interface ShiftDepartmentMapper extends BaseMapper<ShiftDepartmentEntity> {
}
