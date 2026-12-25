package org.dromara.attendance.workflow;

import org.dromara.workflow.api.WorkflowService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 流程定义种子：启动时把 classpath flow/att_*.json 的 7 个审批流
 * 经扩 api 的 WorkflowService.importFlowDefinition 导入并发布。
 * 幂等：同 flowCode 已有已发布定义时 importFlowDefinition 直接跳过。
 * 导入失败抛错阻断启动——流程定义是审批功能的前提，不能静默留下一个没有流程的应用。
 * 注意：种子只负责“首次没有时导入”，不做版本升级；定义改动在 WarmFlow 设计器里另存新版。
 */
@Component
@Order(20)
public class WarmFlowDefinitionSeeder implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(WarmFlowDefinitionSeeder.class);
    private static final List<String> FLOW_CODES = List.of(
            "att_leave", "att_overtime", "att_trip", "att_makeup",
            "att_marriage", "att_maternity", "att_bereavement");

    private final WorkflowService workflowService;

    WarmFlowDefinitionSeeder(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @Override
    public void run(String... args) {
        for (String flowCode : FLOW_CODES) {
            try {
                String json = new ClassPathResource("flow/" + flowCode + ".json")
                        .getContentAsString(StandardCharsets.UTF_8);
                if (!workflowService.importFlowDefinition(json)) {
                    throw new IllegalStateException("导入流程定义返回失败：" + flowCode);
                }
                log.info("流程定义已就绪（已发布或本次导入发布）：{}", flowCode);
            } catch (Exception e) {
                throw new IllegalStateException("导入流程定义失败：" + flowCode, e);
            }
        }
    }
}
