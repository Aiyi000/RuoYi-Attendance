package org.dromara.attendance.workflow;

import org.dromara.attendance.service.Strs;

import org.dromara.attendance.service.OperationLogService;
import org.dromara.attendance.mapper.ApprovalMapper;
import org.dromara.attendance.mapper.AttendanceRecordMapper;
import org.dromara.attendance.mapper.LeaveMapper;
import org.dromara.attendance.domain.Approval;
import org.dromara.attendance.domain.PunchRecordEntity;
import org.dromara.attendance.domain.LeaveRecord;
import org.dromara.attendance.service.DailyCheckService;
import org.dromara.attendance.service.Db;
import org.dromara.attendance.service.HolidayService;
import org.dromara.attendance.service.FlowRuntimeService;
import org.dromara.attendance.service.OvertimeConversionService;
import org.dromara.workflow.api.event.ProcessEvent;
import org.springframework.context.event.EventListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 审批流程事件监听器：监听 ruoyi-api 的 ProcessEvent（RuoYi 全局监听器同步发布，
 * 与办理同事务），按实例状态执行业务副作用与状态同步。
 *
 * - finish：流程完成。LEAVE 请假单变 APPROVED 并扣假期余额；MAKEUP 补卡写回
 *   打卡记录并重算当天核对；OVERTIME 加班转换；并触发结束抄送。
 * - termination：驳回终局，请假单（若已建）变 REJECTED。
 * - cancel / invalid：撤销/作废，请假单变 CANCELLED。
 * - back：退回申请人，申请单置 PENDING_apply 等修改续提交（请假单保持 PENDING）。
 * 中间节点通过不发 ProcessEvent（只发 ProcessTaskEvent），不在这里处理。
 *
 * 不用 flowCode 前缀做事件 condition（考勤流程编码可由假期类型分流配置），
 * 方法内按 businessId 找申请单，再核对 instanceId / flowCode 与申请单一致，
 * 不一致（其它业务单据撞号）直接忽略。终态幂等 guard：已是目标终态直接返回，
 * 不会重复扣余额、重复写卡。
 */
@Component
public class AttendanceFlowListener {
    private static final Logger log = LoggerFactory.getLogger(AttendanceFlowListener.class);
    private final ApprovalMapper approvalMapper;
    private final LeaveMapper leaveMapper;
    private final AttendanceRecordMapper recordMapper;
    private final HolidayService holidayService;
    private final DailyCheckService checkService;
    private final OperationLogService logService;
    private final FlowRuntimeService flowService;
    private final OvertimeConversionService overtimeConversionService;

    public AttendanceFlowListener(ApprovalMapper approvalMapper, LeaveMapper leaveMapper,
                                  AttendanceRecordMapper recordMapper, HolidayService holidayService,
                                  DailyCheckService checkService, OperationLogService logService,
                                  FlowRuntimeService flowService,
                                  OvertimeConversionService overtimeConversionService) {
        this.approvalMapper = approvalMapper; this.leaveMapper = leaveMapper;
        this.recordMapper = recordMapper; this.holidayService = holidayService;
        this.checkService = checkService; this.logService = logService;
        this.flowService = flowService;
        this.overtimeConversionService = overtimeConversionService;
    }

    @EventListener
    public void onProcessEvent(ProcessEvent event) {
        if (event == null || event.getStatus() == null) return;
        String status = event.getStatus();
        if (!List.of("finish", "termination", "cancel", "invalid", "back").contains(status)) {
            return; // 提交/中间状态不做终态处理
        }
        String businessId = event.getBusinessId();
        if (Strs.isBlank(businessId) || !businessId.matches("\\d+")) return;
        Approval approval = approvalMapper.selectById(Long.valueOf(businessId));
        if (approval == null) return;
        // 与申请单核对：实例 id / 流程编码对不上说明不是考勤单据（businessId 撞号），忽略
        if (event.getInstanceId() != null && approval.getFlowInstanceId() != null
                && !event.getInstanceId().equals(approval.getFlowInstanceId())) return;
        if (Strs.isNotBlank(event.getFlowCode()) && Strs.isNotBlank(approval.getFlowCode())
                && !event.getFlowCode().equals(approval.getFlowCode())) return;

        switch (status) {
            case "finish" -> {
                if ("APPROVED".equals(approval.getStatus())) return;
                applyApprovalEffects(approval);
                // 流程结束时触发抄送（人事 + 部门负责人）
                flowService.notifyCcAtEnd(approval);
                approval.setStatus("APPROVED");
                approval.setCurrentStep("DONE");
                approval.setUpdateTime(LocalDateTime.now());
                Db.save(approvalMapper, approval);
                logService.log("审批", "审批通过（流程完成）", "APPROVAL", String.valueOf(approval.getId()),
                        "申请单已通过：" + approval.getApplicantName() + " " + typeName(approval.getType())
                                + "（" + approval.getSubType() + "）", approval.getDeptName());
            }
            case "termination" -> {
                if ("REJECTED".equals(approval.getStatus())) return;
                rejectLinkedLeave(approval);
                approval.setStatus("REJECTED");
                approval.setCurrentStep("DONE");
                approval.setUpdateTime(LocalDateTime.now());
                Db.save(approvalMapper, approval);
                logService.log("审批", "审批驳回（流程结束）", "APPROVAL", String.valueOf(approval.getId()),
                        "申请单被驳回：" + approval.getApplicantName() + " " + typeName(approval.getType()),
                        approval.getDeptName());
            }
            case "cancel", "invalid" -> {
                if ("CANCELLED".equals(approval.getStatus())) return;
                cancelLinkedLeave(approval);
                approval.setStatus("CANCELLED");
                approval.setCurrentStep("DONE");
                approval.setUpdateTime(LocalDateTime.now());
                Db.save(approvalMapper, approval);
                logService.log("审批", "撤销申请", "APPROVAL", String.valueOf(approval.getId()),
                        "申请单已撤销：" + approval.getApplicantName() + " " + typeName(approval.getType()),
                        approval.getDeptName());
            }
            case "back" -> {
                if ("APPROVED".equals(approval.getStatus()) || "REJECTED".equals(approval.getStatus())
                        || "CANCELLED".equals(approval.getStatus())) return;
                approval.setStatus("PENDING_apply");
                approval.setCurrentStep("apply");
                approval.setUpdateTime(LocalDateTime.now());
                Db.save(approvalMapper, approval);
                logService.log("审批", "退回申请人", "APPROVAL", String.valueOf(approval.getId()),
                        "申请单被退回修改：" + approval.getApplicantName() + " " + typeName(approval.getType()),
                        approval.getDeptName());
            }
            default -> {
            }
        }
    }

    /** 流程完成时的业务副作用：请假扣余额、补卡写回打卡记录、加班转调休/转工时。 */
    private void applyApprovalEffects(Approval approval) {
        if ("LEAVE".equals(approval.getType())) {
            applyLeaveApproval(approval);
        } else if ("MAKEUP".equals(approval.getType())) {
            applyMakeupApproval(approval);
        } else if ("OVERTIME".equals(approval.getType())) {
            // 加班转换失败绝不能影响审批完成：只记 warn 日志（服务内部已幂等）。
            try {
                overtimeConversionService.onOvertimeApproved(approval);
            } catch (Exception e) {
                log.warn("加班转换失败（审批单 id={}，不影响审批完成）：{}",
                        approval.getId(), e.getMessage(), e);
            }
        }
        // TRIP：暂无自动副作用，只留审批记录
    }

    private void applyLeaveApproval(Approval approval) {
        LeaveRecord leave = null;
        if (approval.getLeaveId() != null) leave = leaveMapper.selectById(approval.getLeaveId());
        if (leave == null) {
            List<LeaveRecord> linked = leaveMapper.findByApprovalId(approval.getId());
            if (!linked.isEmpty()) leave = linked.get(0);
        }
        if (leave == null) {
            // 兜底：提交时没建单（旧数据）则现在建一条已批准的单
            leave = new LeaveRecord();
            leave.setEmployeeId(approval.getApplicantId());
            leave.setStartDate(approval.getStartTime().toLocalDate());
            leave.setEndDate(approval.getEndTime().toLocalDate());
            leave.setType(mapSubTypeToLeaveType(approval.getSubType()));
            leave.setHours(approval.getDurationHours());
            leave.setStatus("APPROVED");
            leave.setReason(approval.getReason());
            leave.setApprovalId(approval.getId());
            Db.save(leaveMapper, leave);
            approval.setLeaveId(leave.getId());
        } else {
            leave.setStatus("APPROVED");
            Db.save(leaveMapper, leave);
        }
        holidayService.deductOnApprove(leave);
        logService.log("假期余额", "扣减余额", "LEAVE", String.valueOf(leave.getId()),
                "批准请假扣减：" + approval.getApplicantName() + " " + leave.getType()
                        + " " + leave.getHours() + " 小时", approval.getDeptName());
    }

    /** 补卡批准：把补卡时间写回当天打卡记录，并重算当天核对。 */
    private void applyMakeupApproval(Approval approval) {
        if (approval.getMakeupDate() == null || approval.getPunchTime() == null) return;
        PunchRecordEntity rec = recordMapper
                .findByEmployeeIdAndWorkDate(approval.getApplicantId(), approval.getMakeupDate())
                .orElse(null);
        if (rec == null) {
            rec = new PunchRecordEntity();
            rec.setEmployeeId(approval.getApplicantId());
            rec.setWorkDate(approval.getMakeupDate());
            rec.setSource("MAKEUP");
        }
        List<LocalTime> punches = new ArrayList<>(rec.getPunches());
        if (!punches.contains(approval.getPunchTime())) punches.add(approval.getPunchTime());
        rec.setPunches(punches);
        rec.prepareForSave();
        Db.save(recordMapper, rec);
        // 补卡后重算当天的核对（缺卡变正常）
        checkService.runCheck(approval.getMakeupDate(), Set.of(approval.getApplicantId()));
        logService.log("审批", "补卡写回打卡记录", "APPROVAL", String.valueOf(approval.getId()),
                "补卡已写回：" + approval.getApplicantName() + " " + approval.getMakeupDate()
                        + " " + approval.getPunchTime(), approval.getDeptName());
    }

    private void rejectLinkedLeave(Approval approval) {
        setLinkedLeaveStatus(approval, "REJECTED");
    }

    private void cancelLinkedLeave(Approval approval) {
        setLinkedLeaveStatus(approval, "CANCELLED");
    }

    private void setLinkedLeaveStatus(Approval approval, String status) {
        LeaveRecord leave = null;
        if (approval.getLeaveId() != null) leave = leaveMapper.selectById(approval.getLeaveId());
        if (leave == null) {
            List<LeaveRecord> linked = leaveMapper.findByApprovalId(approval.getId());
            if (!linked.isEmpty()) leave = linked.get(0);
        }
        if (leave != null && "PENDING".equals(leave.getStatus())) {
            leave.setStatus(status);
            Db.save(leaveMapper, leave);
        }
    }

    /**
     * 请假子类型 -> LeaveRecord.type：旧四种保持原映射；新假期类型（婚假/产假/丧假/调休假等）
     * 的 code 直接透传（与 leave_types.code 一致），未知/空值归为 OTHER。历史数据按旧 code 直接映射。
     */
    public static String mapSubTypeToLeaveType(String subType) {
        return switch (subType == null ? "" : subType) {
            case "ANNUAL" -> "ANNUAL";
            case "SICK" -> "SICK";
            case "PERSONAL" -> "PERSONAL";
            case "", "OTHER" -> "OTHER";
            default -> subType;
        };
    }

    public static String typeName(String type) {
        return switch (type == null ? "" : type) {
            case "LEAVE" -> "请假";
            case "OVERTIME" -> "加班";
            case "TRIP" -> "出差";
            case "MAKEUP" -> "补卡";
            default -> type;
        };
    }
}
