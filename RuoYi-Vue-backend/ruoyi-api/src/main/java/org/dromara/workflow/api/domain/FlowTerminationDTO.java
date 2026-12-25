package org.dromara.workflow.api.domain;

/**
 * 终止任务请求对象，字段与内部 FlowTerminationBo 对齐。
 *
 * @param taskId  任务 ID
 * @param comment 终止意见
 * @author may
 */
public record FlowTerminationDTO(
    Long taskId,
    String comment
) {
}
