package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.WorkCalendarDayEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 工作日历例外日期 Mapper。
 *
 * <p>注意：自定义 @Select 不走 MyBatis-Plus 逻辑删除与租户拦截的自动拼接，
 * 故显式带 del_flag = '0'；租户隔离在单公司场景关闭多租户后 tenant_id 恒为 0，
 * 后续若启用多租户需在此补 tenant_id 条件（记录为遗留事项）。</p>
 */
@Mapper
public interface WorkCalendarMapper extends BaseMapper<WorkCalendarDayEntity> {

    @Select("SELECT * FROM att_work_calendar WHERE cal_date = #{date} AND del_flag = '0'")
    Optional<WorkCalendarDayEntity> findByDate(@Param("date") LocalDate date);

    @Select("SELECT * FROM att_work_calendar WHERE cal_date >= #{start} AND cal_date <= #{end} "
            + "AND del_flag = '0' ORDER BY cal_date")
    List<WorkCalendarDayEntity> findBetween(@Param("start") LocalDate start, @Param("end") LocalDate end);
}
