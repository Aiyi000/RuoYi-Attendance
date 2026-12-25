package org.dromara.attendance.mapper;

import org.dromara.attendance.domain.Approval;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Mapper
public interface ApprovalMapper extends BaseMapper<Approval> {
    @Select("SELECT * FROM att_approval WHERE del_flag = '0' AND applicant_id = #{applicantId} ORDER BY id DESC")
    List<Approval> findByApplicantId(Long applicantId);

    @Select("SELECT * FROM att_approval WHERE del_flag = '0' AND status = #{status} ORDER BY id DESC")
    List<Approval> findByStatus(String status);

    @Select("SELECT * FROM att_approval WHERE del_flag = '0' AND flow_instance_id = #{flowInstanceId}")
    Approval findByFlowInstanceId(Long flowInstanceId);

    @Select("SELECT * FROM att_approval WHERE del_flag = '0' AND dept_name = #{deptName} AND status IN ('PENDING_DEPT','PENDING_HR') ORDER BY id DESC")
    List<Approval> findPendingByDept(String deptName);
}
