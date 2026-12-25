package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.DingTalkMessageLogEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** DingTalkMessageLogEntity Mapper。租户条件同节假日历口径（单公司关多租户无碍，启用需补）。 */
@Mapper
public interface DingTalkMessageLogMapper extends BaseMapper<DingTalkMessageLogEntity> {
}
