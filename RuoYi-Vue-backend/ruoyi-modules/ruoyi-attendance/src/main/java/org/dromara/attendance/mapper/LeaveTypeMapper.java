package org.dromara.attendance.mapper;

import org.dromara.attendance.domain.LeaveType;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Optional;

@Mapper
public interface LeaveTypeMapper extends BaseMapper<LeaveType> {
    @Select("SELECT * FROM att_leave_type WHERE del_flag = '0' AND code = #{code}")
    Optional<LeaveType> findByCode(String code);

    @Select("SELECT * FROM att_leave_type WHERE del_flag = '0' AND enabled = true ORDER BY sort_order, id")
    List<LeaveType> findEnabled();

    @Select("SELECT * FROM att_leave_type WHERE del_flag = '0' ORDER BY sort_order, id")
    List<LeaveType> findAllOrdered();
}
