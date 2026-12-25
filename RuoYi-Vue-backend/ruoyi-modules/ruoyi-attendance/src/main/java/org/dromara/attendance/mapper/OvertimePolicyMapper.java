package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.OvertimePolicyEntity;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 考勤组加班策略 Mapper。
 *
 * <p>自定义查询走 MyBatis-Plus 条件构造器（逻辑删除自动拼接）；租户条件同节假日历口径，
 * 单公司关闭多租户时 tenant_id 恒 0，启用多租户时需补（遗留事项）。</p>
 */
@Mapper
public interface OvertimePolicyMapper extends BaseMapper<OvertimePolicyEntity> {

    @Select("SELECT * FROM att_overtime_policy WHERE group_id = #{groupId} AND del_flag = '0'")
    Optional<OvertimePolicyEntity> findByGroupId(@Param("groupId") Long groupId);
}
