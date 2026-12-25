package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;

/**
 * 钉钉待办/工作通知发送记录（对应表 {@code att_dingtalk_message_log}，
 * 迁移自原 dingtalk_message_log），排查「为什么没收到」的第一现场。
 * status：OK 接口成功（工作通知有限流，OK 不代表用户一定收到）/ FAILED / MOCK 演示模式未外发。
 */
@TableName("att_dingtalk_message_log")
public class DingTalkMessageLogEntity extends AttBaseEntity {

    /** TODO / TODO_DONE / OA */
    private String type;
    /** 接收人：待办用 unionId，工作通知用 userid */
    private String receiver;
    private String title;
    /** OK / FAILED / MOCK */
    private String status;
    /** 钉钉侧 taskId */
    private String taskId;
    /** 失败返回体，或演示模式下的跳转链接 */
    private String detail;

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getReceiver() { return receiver; }
    public void setReceiver(String receiver) { this.receiver = receiver; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}
