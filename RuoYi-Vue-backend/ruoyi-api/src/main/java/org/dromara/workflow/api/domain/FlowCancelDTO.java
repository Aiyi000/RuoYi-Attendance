package org.dromara.workflow.api.domain;

/**
 * 撤销流程请求对象，字段与内部 FlowCancelBo 对齐。
 *
 * @param businessId 业务 ID
 * @param message    撤销说明
 * @author may
 */
public record FlowCancelDTO(
    String businessId,
    String message
) {
}
