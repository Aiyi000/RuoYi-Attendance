package org.dromara.attendance.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * WarmFlow 2.1.1 引擎表的只读直查（列名以 ry_workflow.sql 为准）。
 * 考勤模块只依赖 ruoyi-api，不引引擎实体，查询结果落本地行对象
 * （FlowTaskRow / FlowHisTaskRow / FlowInstanceRow / FlowNodeRow / FlowSkipRow）。
 * flow_user.type：1 待办审批人、2 转办人、3 委托人、4 抄送人；办理人查询只取 1/2/3。
 * del_flag：'0' 未删。已发布定义：flow_definition.is_publish = 1。
 */
@Mapper
public interface WarmFlowQueryMapper {

    String TASK_COLS = "t.id AS \"id\", t.definition_id AS \"definitionId\", t.instance_id AS \"instanceId\", "
            + "t.node_code AS \"nodeCode\", t.node_name AS \"nodeName\", t.node_type AS \"nodeType\", "
            + "t.flow_status AS \"flowStatus\", t.create_by AS \"createBy\", "
            + "t.create_time AS \"createTime\", t.update_time AS \"updateTime\"";

    String HIS_COLS = "id, definition_id AS \"definitionId\", instance_id AS \"instanceId\", "
            + "task_id AS \"taskId\", node_code AS \"nodeCode\", node_name AS \"nodeName\", "
            + "node_type AS \"nodeType\", target_node_code AS \"targetNodeCode\", "
            + "target_node_name AS \"targetNodeName\", approver, cooperate_type AS \"cooperateType\", "
            + "collaborator, skip_type AS \"skipType\", flow_status AS \"flowStatus\", message, "
            + "create_time AS \"createTime\", update_time AS \"updateTime\"";

    String INSTANCE_COLS = "id, definition_id AS \"definitionId\", business_id AS \"businessId\", "
            + "node_type AS \"nodeType\", node_code AS \"nodeCode\", node_name AS \"nodeName\", "
            + "flow_status AS \"flowStatus\", create_by AS \"createBy\", "
            + "create_time AS \"createTime\", update_time AS \"updateTime\"";

    String NODE_COLS = "n.id, n.definition_id AS \"definitionId\", n.node_type AS \"nodeType\", "
            + "n.node_code AS \"nodeCode\", n.node_name AS \"nodeName\", "
            + "n.permission_flag AS \"permissionFlag\", n.node_ratio AS \"nodeRatio\", "
            + "n.ext, n.event_type AS \"eventType\"";

    /** 某用户的待办任务（他是办理人且任务未删；含转办/委托后的办理人）。 */
    @Select("SELECT " + TASK_COLS + " FROM flow_task t JOIN flow_user u ON u.associated = t.id "
            + "WHERE u.processed_by = #{userId} AND u.type IN ('1', '2', '3') "
            + "AND t.del_flag = '0' AND u.del_flag = '0' ORDER BY t.id DESC")
    List<FlowTaskRow> findTodoByUser(@Param("userId") String userId);

    /** 某流程实例的全部历史任务（按 id 升序，即办理先后顺序）。 */
    @Select("SELECT " + HIS_COLS + " FROM flow_his_task WHERE instance_id = #{instanceId} "
            + "AND del_flag = '0' ORDER BY id ASC")
    List<FlowHisTaskRow> findHistoryByInstanceId(@Param("instanceId") Long instanceId);

    /** 某流程实例的当前待办任务。 */
    @Select("SELECT " + TASK_COLS + " FROM flow_task t WHERE t.instance_id = #{instanceId} "
            + "AND t.del_flag = '0' ORDER BY t.id ASC")
    List<FlowTaskRow> findTasksByInstanceId(@Param("instanceId") Long instanceId);

    /** 全部当前待办任务（超时检查用，靠 instanceId 反查 att_approval 过滤考勤单）。 */
    @Select("SELECT " + TASK_COLS + " FROM flow_task t WHERE t.del_flag = '0' ORDER BY t.id ASC")
    List<FlowTaskRow> findPendingTasks();

    /** 某待办任务的办理人 userId 列表（flow_user.type 1/2/3；转办后新办理人为 type='2'）。 */
    @Select("SELECT processed_by FROM flow_user WHERE associated = #{taskId} "
            + "AND type IN ('1', '2', '3') AND del_flag = '0'")
    List<String> findHandlersByTaskId(@Param("taskId") Long taskId);

    /** 按实例 id 查流程实例。 */
    @Select("SELECT " + INSTANCE_COLS + " FROM flow_instance WHERE id = #{instanceId} AND del_flag = '0'")
    FlowInstanceRow findInstanceById(@Param("instanceId") Long instanceId);

    /** 按业务 id（att_approval.id 字符串）查流程实例。 */
    @Select("SELECT " + INSTANCE_COLS + " FROM flow_instance WHERE business_id = #{businessId} "
            + "AND del_flag = '0' ORDER BY id DESC LIMIT 1")
    FlowInstanceRow findInstanceByBusinessId(@Param("businessId") String businessId);

    /** 已发布定义的全部节点。 */
    @Select("SELECT " + NODE_COLS + " FROM flow_node n JOIN flow_definition d ON d.id = n.definition_id "
            + "WHERE d.flow_code = #{flowCode} AND d.is_publish = 1 AND d.del_flag = '0' AND n.del_flag = '0' "
            + "ORDER BY n.id ASC")
    List<FlowNodeRow> findPublishedNodes(@Param("flowCode") String flowCode);

    /** 已发布定义中某节点（无则 null）。 */
    @Select("SELECT " + NODE_COLS + " FROM flow_node n JOIN flow_definition d ON d.id = n.definition_id "
            + "WHERE d.flow_code = #{flowCode} AND d.is_publish = 1 AND d.del_flag = '0' AND n.del_flag = '0' "
            + "AND n.node_code = #{nodeCode} ORDER BY n.id DESC LIMIT 1")
    FlowNodeRow findPublishedNode(@Param("flowCode") String flowCode, @Param("nodeCode") String nodeCode);

    /** 已发布定义中某节点的全部出边。 */
    @Select("SELECT s.id, s.definition_id AS \"definitionId\", s.now_node_code AS \"nowNodeCode\", "
            + "s.next_node_code AS \"nextNodeCode\", s.skip_type AS \"skipType\", "
            + "s.skip_name AS \"skipName\", s.skip_condition AS \"skipCondition\" "
            + "FROM flow_skip s JOIN flow_definition d ON d.id = s.definition_id "
            + "WHERE d.flow_code = #{flowCode} AND d.is_publish = 1 AND d.del_flag = '0' AND s.del_flag = '0' "
            + "AND s.now_node_code = #{nodeCode} ORDER BY s.id ASC")
    List<FlowSkipRow> findOutgoingSkips(@Param("flowCode") String flowCode,
                                        @Param("nodeCode") String nodeCode);

    /** 部门负责人 userId（sys_dept.leader，未维护时为 null）。 */
    @Select("SELECT leader FROM sys_dept WHERE dept_id = #{deptId} AND del_flag = '0'")
    Long findDeptLeaderId(@Param("deptId") Long deptId);

    /** 直接给待办任务写入办理人（空办理人兜底备用；正常路径空办理人自动通过，不走这里）。 */
    @Insert("INSERT INTO flow_user (type, processed_by, associated, del_flag) "
            + "VALUES ('1', #{userId}, #{taskId}, '0')")
    void assignHandler(@Param("taskId") Long taskId, @Param("userId") String userId);
}
