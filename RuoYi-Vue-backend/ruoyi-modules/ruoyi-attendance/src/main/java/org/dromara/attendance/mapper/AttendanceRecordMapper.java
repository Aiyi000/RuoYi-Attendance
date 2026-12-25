package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.PunchRecordEntity;
import java.time.LocalDate;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 打卡记录 Mapper（移植代码沿用原 AttendanceRecordMapper 名，实体为 PunchRecordEntity）。
 */
@Mapper
public interface AttendanceRecordMapper extends BaseMapper<PunchRecordEntity> {

    @Select("SELECT * FROM att_punch_record WHERE employee_id = #{employeeId} "
            + "AND work_date = #{workDate} AND del_flag = '0'")
    Optional<PunchRecordEntity> findByEmployeeIdAndWorkDate(@Param("employeeId") Long employeeId,
                                                            @Param("workDate") LocalDate workDate);
}
