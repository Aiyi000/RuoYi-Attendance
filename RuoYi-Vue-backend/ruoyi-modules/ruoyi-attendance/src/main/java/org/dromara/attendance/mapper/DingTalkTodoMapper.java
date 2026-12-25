package org.dromara.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.dromara.attendance.domain.DingTalkTodoEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** DingTalkTodoEntity Mapper。租户条件同节假日历口径（单公司关多租户无碍，启用需补）。 */
@Mapper
public interface DingTalkTodoMapper extends BaseMapper<DingTalkTodoEntity> {

    /** 按 sourceId 查待办映射（建待办前防重复）。 */
    @Select("SELECT * FROM att_dingtalk_todo WHERE source_id = #{sourceId} AND del_flag = '0'")
    DingTalkTodoEntity findBySourceId(@Param("sourceId") String sourceId);

    /** 某审批单名下全部待办（撤销时批量置完成）。 */
    @Select("SELECT * FROM att_dingtalk_todo WHERE approval_id = #{approvalId} AND del_flag = '0'")
    java.util.List<DingTalkTodoEntity> findByApprovalId(@Param("approvalId") Long approvalId);
}
