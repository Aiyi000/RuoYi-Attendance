package org.dromara.attendance.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 编程式操作日志落若依 sys_oper_log（排班 diff 明细降级为文本存 oper_param）。 */
@Mapper
public interface OperLogMapper {

    @Insert("INSERT INTO sys_oper_log (oper_id, title, business_type, method, operator_type, oper_name, "
            + "user_id, dept_name, oper_param, status, oper_time) VALUES (#{operId}, #{title}, 0, #{method}, 1, "
            + "#{operName}, #{userId}, #{deptName}, #{detail}, 0, NOW())")
    int insert(@Param("operId") long operId, @Param("title") String title, @Param("method") String method,
               @Param("operName") String operName, @Param("userId") Long userId,
               @Param("deptName") String deptName, @Param("detail") String detail);
}
