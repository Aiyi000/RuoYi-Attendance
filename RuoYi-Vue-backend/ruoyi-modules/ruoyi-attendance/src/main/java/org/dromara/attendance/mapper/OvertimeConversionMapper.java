package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.OvertimeConversionEntity;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * OvertimeConversion Mapper。自定义查询走 MyBatis-Plus 条件构造器（逻辑删除自动拼接）；
 * 租户条件同节假日历口径，单公司关闭多租户时 tenant_id 恒 0，启用多租户时需补（遗留事项）。
 */
@Mapper
public interface OvertimeConversionMapper extends BaseMapper<OvertimeConversionEntity> {

    @Select("SELECT * FROM att_overtime_conversion WHERE approval_id = #{approvalId} AND del_flag = '0'")
    Optional<OvertimeConversionEntity> findByApprovalId(@Param("approvalId") Long approvalId);

    @Select("SELECT * FROM att_overtime_conversion WHERE employee_id = #{employeeId} AND del_flag = '0' ORDER BY id DESC")
    List<OvertimeConversionEntity> findByEmployeeId(@Param("employeeId") Long employeeId);
}
