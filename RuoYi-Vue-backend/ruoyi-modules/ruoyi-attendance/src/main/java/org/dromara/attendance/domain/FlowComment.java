package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 审批评论。对应表 att_flow_comment。 */
@TableName("att_flow_comment")
public class FlowComment extends AttBaseEntity {

    private Long approvalId;
    private Long userId;
    private String userName;
    private String content;

    public Long getApprovalId() { return approvalId; }
    public void setApprovalId(Long approvalId) { this.approvalId = approvalId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
