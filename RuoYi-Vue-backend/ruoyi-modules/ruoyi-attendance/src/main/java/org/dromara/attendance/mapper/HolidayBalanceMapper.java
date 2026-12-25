package org.dromara.attendance.mapper;

import org.dromara.attendance.domain.HolidayBalance;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.List;
import java.util.Optional;

@Mapper
public interface HolidayBalanceMapper extends BaseMapper<HolidayBalance> {
    @Select("SELECT * FROM att_holiday_balance WHERE del_flag = '0' AND employee_id = #{employeeId} AND balance_year = #{year}")
    Optional<HolidayBalance> findByEmployeeIdAndBalanceYear(Long employeeId, int year);

    @Select("SELECT * FROM att_holiday_balance WHERE del_flag = '0' AND balance_year = #{year}")
    List<HolidayBalance> findByBalanceYear(int year);
}
