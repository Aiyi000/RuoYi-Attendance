package org.dromara.attendance.web;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.attendance.service.ForbiddenException;

import org.dromara.attendance.domain.Approval;
import org.dromara.attendance.service.ApprovalService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 审批申请接口（WarmFlow 引擎驱动）。
 * 提交/审批/驳回/撤销的操作日志由 @OperationLog 切面记录；
 * 业务副作用（请假扣余额、补卡写回）由 AttendanceFlowListener 在流程完成时执行。
 */
@RestController
@RequestMapping("/attendance/approvals")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(prefix = "attendance", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ApprovalController {
    private final ApprovalService service;

    ApprovalController(ApprovalService service) { this.service = service; }

    /** 提交申请：{type, subType, startTime, endTime, durationHours, reason, makeupDate?, punchTime?} */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping
        public R<Approval> submit(@RequestBody Approval input) {
        return R.ok(service.submit(input));
    }

    /** 列表：scope=mine（我的）| pending（待我审批）| all（全部，HR/ADMIN；部门负责人看本部门+自己的）。
     * month 可选（YYYY-MM）：按申请的起止月份筛选（补卡的起止时间就是补卡时间）。 */
    @SaCheckPermission("attendance:approval:read")
    @GetMapping
    public R<Page<Approval>> list(@RequestParam(value = "scope", defaultValue = "mine") String scope,
                               @RequestParam(value = "page", defaultValue = "1") long page,
                               @RequestParam(value = "size", defaultValue = "10") long size,
                               @RequestParam(value = "month", required = false) String month) {
        return R.ok(service.list(scope, page, size, month));
    }


    /** 自选审批人节点（WarmFlow 版无自选节点配置，恒返回空，前端据此不渲染选人）。 */
    @SaCheckPermission("attendance:approval:read")
    @GetMapping("/self-select-nodes")
    public R<Map<String, String>> selfSelectNodes(@RequestParam(value = "flowCode", required = false) String flowCode) {
        return R.ok(Map.of());
    }

    /** 详情：申请单 + WarmFlow 历史任务时间线。 */
    @SaCheckPermission("attendance:approval:read")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable("id") Long id) {
        return R.ok(service.detail(id));
    }

    /** 批准当前环节（taskId 可选：并行分支下指定要批的待办）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/approve")
        public R<Approval> approve(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, String> body) {
        String comment = body == null ? null : body.get("comment");
        Long taskId = body == null || body.get("taskId") == null ? null : Long.valueOf(body.get("taskId"));
        return R.ok(service.approve(id, comment, taskId));
    }

    /** 驳回：任一步驳回即结束流程（taskId 可选：并行分支下指定要驳的待办）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/reject")
        public R<Approval> reject(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, String> body) {
        String comment = body == null ? null : body.get("comment");
        Long taskId = body == null || body.get("taskId") == null ? null : Long.valueOf(body.get("taskId"));
        return R.ok(service.reject(id, comment, taskId));
    }

    /** 办理：办理人节点由办理人提交业务动作，流程继续（taskId 可选）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/handle")
        public R<Approval> handle(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, String> body) {
        String comment = body == null ? null : body.get("comment");
        Long taskId = body == null || body.get("taskId") == null ? null : Long.valueOf(body.get("taskId"));
        return R.ok(service.handle(id, comment, taskId));
    }

    /** 撤销：仅申请人本人在待审批时可撤销。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/cancel")
        public R<Approval> cancel(@PathVariable("id") Long id) {
        return R.ok(service.cancel(id));
    }

    /** 转交：当前办理人把待办转给另一人（{toUserId, comment, taskId?}）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/transfer")
        public R<Map<String, Object>> transfer(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body) {
        Long taskId = body == null ? null : longOf(body, "taskId");
        Long toUserId = body == null ? null : longOf(body, "toUserId");
        String comment = body == null ? null : strOf(body, "comment");
        return R.ok(service.transfer(id, taskId, toUserId, comment));
    }

    /** 加签：当前办理人增加办理人（{userIds: [], comment, taskId?}）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/add-sign")
        public R<Map<String, Object>> addSign(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body) {
        Long taskId = body == null ? null : longOf(body, "taskId");
        String comment = body == null ? null : strOf(body, "comment");
        java.util.List<Long> userIds = new java.util.ArrayList<>();
        if (body != null && body.get("userIds") instanceof java.util.List<?> list) {
            for (Object o : list) {
                if (o != null) userIds.add(Long.valueOf(String.valueOf(o)));
            }
        }
        return R.ok(service.addSign(id, taskId, userIds, comment));
    }

    /** 退回：当前办理人把申请退回指定节点重走（{targetNodeCode, comment, taskId?}；未指定目标则退回上一环节）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/return")
        public R<Map<String, Object>> returnToNode(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body) {
        Long taskId = body == null ? null : longOf(body, "taskId");
        String targetNodeCode = body == null ? null : strOf(body, "targetNodeCode");
        String comment = body == null ? null : strOf(body, "comment");
        return R.ok(service.returnToNode(id, taskId, targetNodeCode, comment));
    }

    /** 评论：在申请单上留言（{comment}）。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/comment")
    public R<Map<String, Object>> addComment(@PathVariable("id") Long id, @RequestBody(required = false) Map<String, Object> body) {
        String comment = body == null ? null : strOf(body, "comment");
        return R.ok(service.addComment(id, comment));
    }

    /** 存草稿：只建申请单，不启动流程实例。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/draft")
    public R<Approval> saveDraft(@RequestBody Approval input) {
        return R.ok(service.saveDraft(input));
    }

    /** 提交草稿：按草稿内容启动流程实例。 */
    @SaCheckPermission("attendance:approval:write")
    @Log(title = "考勤-考勤审批相关写操作", businessType = BusinessType.OTHER)
    @PostMapping("/{id}/submit-draft")
        public R<Approval> submitDraft(@PathVariable("id") Long id) {
        return R.ok(service.submitDraft(id));
    }

    private static Long longOf(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : Long.valueOf(String.valueOf(v));
    }

    private static String strOf(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
