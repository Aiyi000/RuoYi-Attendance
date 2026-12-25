package org.dromara.attendance.service;

import org.dromara.attendance.config.AttendanceDingTalkProperties;
import org.dromara.attendance.domain.DingTalkMessageLogEntity;
import org.dromara.attendance.domain.DingTalkTodoEntity;
import org.dromara.attendance.mapper.DingTalkMessageLogMapper;
import org.dromara.attendance.mapper.DingTalkTodoMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * 钉钉通知：待办（主）+ 工作通知（辅），阶段 2d 平移原 DingTalkNotifyService。
 *
 * <p>待办 POST /v1.0/todo/users/{unionId}/tasks（sourceId=approval-{id}-{stepKey} 防重，
 * 会签多执行人共用一条）；环节完成 PUT .../executorStatus 置完成（官方接口，
 * 非 POST）；结果 OA 工作通知 asyncsend_v2。mock 模式只落
 * att_dingtalk_todo/message_log 不外发，返回 mock taskId。</p>
 */
@Service
public class DingTalkNotifyService {

    private final DingTalkClient client;
    private final AttendanceDingTalkProperties props;
    private final DingTalkTodoMapper todoMapper;
    private final DingTalkMessageLogMapper logMapper;

    public DingTalkNotifyService(DingTalkClient client, DingTalkTodoMapper todoMapper,
                                 DingTalkMessageLogMapper logMapper) {
        this.client = client;
        this.props = client.properties();
        this.todoMapper = todoMapper;
        this.logMapper = logMapper;
    }

    /** 小程序审批详情链接（eapp:// 直达，须小程序发消息且已发布）。 */
    public String approvalMiniappUrl(Long approvalId) {
        return "eapp://pages/detail/index?id=" + approvalId;
    }

    /** 给当前环节审批人创建待办（已有映射直接复用，不重复创建）。 */
    public String createApprovalTodo(Long approvalId, String stepKey, List<String> executorUnionIds,
                                     String creatorUnionId, String subject, String description,
                                     Long dueTimeMillis) {
        if (!props.isNotifyEnabled() || executorUnionIds == null || executorUnionIds.isEmpty()) {
            return null;
        }
        String sourceId = "approval-" + approvalId + "-" + stepKey;
        DingTalkTodoEntity existing = todoMapper.findBySourceId(sourceId);
        if (existing != null && existing.getTaskId() != null) {
            return existing.getTaskId();
        }
        String detailUrl = approvalMiniappUrl(approvalId);
        if (client.isMockMode()) {
            String taskId = "mock-task-" + approvalId + "-" + stepKey;
            saveTodo(approvalId, sourceId, taskId, executorUnionIds.get(0), dueTimeMillis);
            log("TODO", String.join(",", executorUnionIds), subject, "MOCK", taskId, null);
            return taskId;
        }
        Map<String, Object> body = new HashMap<>();
        body.put("sourceId", sourceId);
        body.put("subject", subject);
        body.put("creatorId", creatorUnionId);
        body.put("description", description == null ? "" : description);
        if (dueTimeMillis != null) {
            body.put("dueTime", dueTimeMillis);
        }
        body.put("executorIds", executorUnionIds);
        body.put("participantIds", List.of(creatorUnionId));
        body.put("detailUrl", Map.of("appUrl", detailUrl, "pcUrl", detailUrl));
        body.put("isOnlyShowExecutor", true);
        body.put("notifyConfigs", Map.of("dingNotify", "1"));
        JsonNode node = client.v1("POST",
                "/v1.0/todo/users/" + executorUnionIds.get(0) + "/tasks?operatorId=" + creatorUnionId, body);
        String taskId = node == null ? null : node.path("id").asString(null);
        if (taskId == null || taskId.isBlank()) {
            log("TODO", String.join(",", executorUnionIds), subject, "FAILED", null,
                    node == null ? "无响应" : node.toString());
            throw new IllegalStateException("创建钉钉待办失败");
        }
        saveTodo(approvalId, sourceId, taskId, executorUnionIds.get(0), dueTimeMillis);
        log("TODO", String.join(",", executorUnionIds), subject, "OK", taskId, null);
        return taskId;
    }

    /** 环节完成后把该环节待办置完成（已完成跳过）。 */
    public void completeApprovalTodo(Long approvalId, String stepKey) {
        if (!props.isNotifyEnabled()) {
            return;
        }
        DingTalkTodoEntity todo = todoMapper.findBySourceId("approval-" + approvalId + "-" + stepKey);
        if (todo == null || todo.getTaskId() == null || "DONE".equals(todo.getStatus())) {
            return;
        }
        completeOne(todo, "审批单 " + approvalId + " 环节 " + stepKey + " 待办置完成");
    }

    /** 撤销：名下全部未完成待办置完成。 */
    public void completeAllTodos(Long approvalId) {
        if (!props.isNotifyEnabled()) {
            return;
        }
        for (DingTalkTodoEntity todo : todoMapper.findByApprovalId(approvalId)) {
            if ("DONE".equals(todo.getStatus()) || todo.getTaskId() == null) {
                continue;
            }
            try {
                completeOne(todo, "审批单 " + approvalId + " 撤销，待办置完成");
            } catch (Exception e) {
                // 单条失败不挡其余（原口径），失败已落 message_log
            }
        }
        log("TODO_DONE", "", "审批单 " + approvalId + " 撤销，名下待办全部置完成",
                client.isMockMode() ? "MOCK" : "OK", null, null);
    }

    private void completeOne(DingTalkTodoEntity todo, String title) {
        if (client.isMockMode()) {
            todo.setStatus("DONE");
            Db.save(todoMapper, todo);
            log("TODO_DONE", todo.getExecutorUnionid(), title, "MOCK", todo.getTaskId(), null);
            return;
        }
        // 官方接口 UpdateTodoTaskExecutorStatus：PUT .../executorStatus，
        // body {executorStatusList:[{id:unionId,isDone:true}]}，成功 {"result":true}
        Map<String, Object> body = Map.of("executorStatusList",
                List.of(Map.of("id", todo.getExecutorUnionid(), "isDone", true)));
        JsonNode node = client.v1("PUT", "/v1.0/todo/users/" + todo.getExecutorUnionid()
                + "/tasks/" + todo.getTaskId() + "/executorStatus", body);
        if (node == null || !node.path("result").asBoolean(false)) {
            log("TODO_DONE", todo.getExecutorUnionid(), title, "FAILED", todo.getTaskId(),
                    node == null ? "无响应" : node.toString());
            throw new IllegalStateException("钉钉待办置完成失败");
        }
        todo.setStatus("DONE");
        Db.save(todoMapper, todo);
        log("TODO_DONE", todo.getExecutorUnionid(), title, "OK", todo.getTaskId(), null);
    }

    /** 给申请人发 OA 工作通知（审批结果，userid 接收）。 */
    public void sendApprovalResult(Long approvalId, String userId, String title,
                                   List<Map<String, String>> form, String statusValue) {
        if (!props.isNotifyEnabled()) {
            return;
        }
        String messageUrl = approvalMiniappUrl(approvalId);
        if (client.isMockMode()) {
            log("OA", userId, title, "MOCK", null, messageUrl);
            return;
        }
        Map<String, Object> oaBody = new HashMap<>();
        oaBody.put("title", title);
        if (form != null && !form.isEmpty()) {
            oaBody.put("form", form);
        }
        Map<String, Object> oa = new HashMap<>();
        oa.put("message_url", messageUrl);
        oa.put("head", Map.of("bgcolor", "FF0F766E", "text", "考勤审批"));
        oa.put("body", oaBody);
        if (statusValue != null) {
            oa.put("status_bar", Map.of("status_value", statusValue, "status_bg", "0xFF0F766E"));
        }
        Map<String, Object> msg = Map.of(
                "agent_id", Long.parseLong(props.getAgentId()),
                "userid_list", userId,
                "msg", Map.of("msgtype", "oa", "oa", oa));
        JsonNode node = client.postJson("/topapi/message/corpconversation/asyncsend_v2",
                client.legacyToken(), msg);
        if (node == null || node.path("errcode").asInt(-1) != 0) {
            log("OA", userId, title, "FAILED", null, node == null ? "无响应" : node.toString());
            throw new IllegalStateException("发送钉钉工作通知失败");
        }
        log("OA", userId, title, "OK", String.valueOf(node.path("task_id").asLong(0)), null);
    }

    private void saveTodo(Long approvalId, String sourceId, String taskId, String executorUnionId,
                          Long dueTimeMillis) {
        DingTalkTodoEntity todo = new DingTalkTodoEntity();
        todo.setApprovalId(approvalId);
        todo.setSourceId(sourceId);
        todo.setTaskId(taskId);
        todo.setExecutorUnionid(executorUnionId);
        todo.setStatus("TODO");
        if (dueTimeMillis != null) {
            todo.setDueTime(LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(dueTimeMillis), ZoneId.systemDefault()));
        }
        Db.save(todoMapper, todo);
    }

    private void log(String type, String receiver, String title, String status,
                     String taskId, String detail) {
        DingTalkMessageLogEntity record = new DingTalkMessageLogEntity();
        record.setType(type);
        record.setReceiver(receiver);
        record.setTitle(title);
        record.setStatus(status);
        record.setTaskId(taskId);
        record.setDetail(detail == null ? null
                : detail.length() > 2000 ? detail.substring(0, 2000) : detail);
        logMapper.insert(record);
    }
}
