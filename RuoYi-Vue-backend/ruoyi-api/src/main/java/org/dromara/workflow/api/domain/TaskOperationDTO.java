package org.dromara.workflow.api.domain;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 任务操作请求对象（委派/转办/加签/减签），字段与内部 TaskOperationBo 对齐。
 *
 * @author AprilWind
 */
@Data
public class TaskOperationDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 委派/转办人的用户ID（委派/转办操作必填）
     */
    private String userId;

    /**
     * 加签/减签人的用户ID列表（加签/减签操作必填）
     */
    private List<String> userIds;

    /**
     * 任务ID（必填）
     */
    private Long taskId;

    /**
     * 消息类型
     */
    private List<String> messageType;

    /**
     * 意见或备注信息（可选）
     */
    private String message;

}
