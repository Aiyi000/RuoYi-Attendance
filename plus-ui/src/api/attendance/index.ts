import request from '@/utils/request';
import type {
  Approval,
  ApprovalDetail,
  AttDepartmentOption,
  AttNotification,
  AttPage,
  DailyCheckRow,
  DingTalkStatus,
  HolidayBalanceRow,
  LeaveBalanceRow,
  LeaveType,
  MonthlyDeptRow,
  MonthlyDetail,
  OvertimeConversionRow,
  OvertimePolicyRow,
  PunchRow,
  SaveLeaveTypePayload,
  SaveOvertimePolicyPayload,
  SavePunchPayload,
  SubmitApprovalPayload,
  SyncRun,
  AttEmployee,
  AttGroup,
  AttGroupOption,
  AttShift,
  MonthGrid,
  SaveEmployeePayload,
  SaveGroupPayload,
  SaveMonthGridPayload,
  SaveMonthGridResult,
  SaveShiftPayload,
  SaveWorkCalendarDayPayload,
  WorkCalendarDay,
} from '@/api/attendance/types';

/**
 * 考勤插件接口封装（对应后端 `/api/v1/plugins/attendance/**`，http 基址已含 /api/v1）。
 * 阶段 3a：员工档案 / 班次 / 考勤组 / 月排班 / 节假日历；阶段 3b：核对 / 月报 / 审批 / 流程 / 假期加班 / 钉钉 / 通知。
 */
const BASE = '/attendance';


// RuoYi request 不解包（{code:200,msg,data}），薄适配为 BootFather 版 http 语义（直接返回 data）
const http = {
  get: <T>(url: string, opts?: { params?: Record<string, unknown> }): Promise<T> =>
    request({ url, method: 'get', params: opts?.params }).then((r: any) => r.data as T),
  post: <T>(url: string, data?: unknown, opts?: { params?: Record<string, unknown> }): Promise<T> =>
    request({ url, method: 'post', data, params: opts?.params }).then((r: any) => r.data as T),
  put: <T>(url: string, data?: unknown, opts?: { params?: Record<string, unknown> }): Promise<T> =>
    request({ url, method: 'put', data, params: opts?.params }).then((r: any) => r.data as T),
  delete: <T>(url: string): Promise<T> =>
    request({ url, method: 'delete' }).then((r: any) => r.data as T)
};

export const attendanceApi = {
  // 员工档案（attendance:employee:read/write）
  listEmployees(): Promise<AttEmployee[]> {
    return http.get<AttEmployee[]>(`${BASE}/employees`);
  },
  listDepartmentOptions(): Promise<AttDepartmentOption[]> {
    return http.get<AttDepartmentOption[]>(`${BASE}/employees/departments`);
  },
  createEmployee(payload: SaveEmployeePayload): Promise<AttEmployee> {
    return http.post<AttEmployee>(`${BASE}/employees`, payload);
  },
  updateEmployee(id: number, payload: SaveEmployeePayload): Promise<AttEmployee> {
    return http.put<AttEmployee>(`${BASE}/employees/${id}`, payload);
  },

  // 班次（attendance:shift:read/write，删除也在 write 内：人事可删，与原系统一致）
  listShifts(): Promise<AttShift[]> {
    return http.get<AttShift[]>(`${BASE}/shifts`);
  },
  listEnabledShifts(deptId?: number): Promise<AttShift[]> {
    return http.get<AttShift[]>(`${BASE}/shifts/enabled`, {
      params: deptId !== undefined ? { deptId } : undefined,
    });
  },
  createShift(payload: SaveShiftPayload): Promise<AttShift> {
    return http.post<AttShift>(`${BASE}/shifts`, payload);
  },
  updateShift(id: number, payload: SaveShiftPayload): Promise<AttShift> {
    return http.put<AttShift>(`${BASE}/shifts/${id}`, payload);
  },
  deleteShift(id: number): Promise<void> {
    return http.delete<void>(`${BASE}/shifts/${id}`);
  },

  // 考勤组（attendance:group:read/write/delete，删除仅超级管理员）
  listGroups(): Promise<AttGroup[]> {
    return http.get<AttGroup[]>(`${BASE}/groups`);
  },
  listGroupOptions(): Promise<AttGroupOption[]> {
    return http.get<AttGroupOption[]>(`${BASE}/groups/options`);
  },
  createGroup(payload: SaveGroupPayload): Promise<AttGroup> {
    return http.post<AttGroup>(`${BASE}/groups`, payload);
  },
  updateGroup(groupId: number, payload: SaveGroupPayload): Promise<AttGroup> {
    return http.put<AttGroup>(`${BASE}/groups/${groupId}`, payload);
  },
  deleteGroup(groupId: number): Promise<Record<string, unknown>> {
    return http.delete<Record<string, unknown>>(`${BASE}/groups/${groupId}`);
  },

  // 月排班（attendance:schedule:read/write，人事无 write 故只读）
  getMonthGrid(groupId: number | null, year: number, month: number): Promise<MonthGrid> {
    return http.get<MonthGrid>(`${BASE}/schedules/grid`, {
      params: { ...(groupId !== null ? { groupId } : {}), year, month },
    });
  },
  saveMonthGrid(payload: SaveMonthGridPayload): Promise<SaveMonthGridResult> {
    return http.post<SaveMonthGridResult>(`${BASE}/schedules/grid`, payload);
  },
  reorderEmployees(deptId: number, employeeIds: number[]): Promise<void> {
    return http.put<void>(`${BASE}/schedules/order`, { deptId, employeeIds });
  },

  // 节假日历（attendance:calendar:read/write/delete，删除仅超级管理员）
  getWorkCalendarMonth(year: number, month: number): Promise<Record<string, WorkCalendarDay>> {
    return http.get<Record<string, WorkCalendarDay>>(`${BASE}/work-calendar`, {
      params: { year, month },
    });
  },
  listWorkCalendarYear(year: number): Promise<WorkCalendarDay[]> {
    return http.get<WorkCalendarDay[]>(`${BASE}/work-calendar/year`, { params: { year } });
  },
  createWorkCalendarDay(payload: SaveWorkCalendarDayPayload): Promise<WorkCalendarDay> {
    return http.post<WorkCalendarDay>(`${BASE}/work-calendar`, payload);
  },
  updateWorkCalendarDay(id: number, payload: SaveWorkCalendarDayPayload): Promise<WorkCalendarDay> {
    return http.put<WorkCalendarDay>(`${BASE}/work-calendar/${id}`, payload);
  },
  deleteWorkCalendarDay(id: number): Promise<void> {
    return http.delete<void>(`${BASE}/work-calendar/${id}`);
  },

  // 每日核对（attendance:check:read/run、attendance:punch:write）
  listDailyCheck(date: string): Promise<DailyCheckRow[]> {
    return http.get<DailyCheckRow[]>(`${BASE}/check`, { params: { date } });
  },
  runDailyCheck(date: string): Promise<DailyCheckRow[]> {
    return http.post<DailyCheckRow[]>(`${BASE}/check/run`, undefined, { params: { date } });
  },
  listPunches(date: string): Promise<PunchRow[]> {
    return http.get<PunchRow[]>(`${BASE}/check/punches`, { params: { date } });
  },
  savePunch(payload: SavePunchPayload): Promise<PunchRow> {
    return http.post<PunchRow>(`${BASE}/check/punches`, payload);
  },

  // 月度报表（attendance:report:read；groupId=-1 表示未分组）
  getMonthlyDeptReport(year: number, month: number): Promise<MonthlyDeptRow[]> {
    return http.get<MonthlyDeptRow[]>(`${BASE}/reports/monthly`, { params: { year, month } });
  },
  getMonthlyDetail(
    groupId: number | null,
    deptId: number | null,
    year: number,
    month: number,
    onlyAbnormal: boolean,
  ): Promise<MonthlyDetail> {
    return http.get<MonthlyDetail>(`${BASE}/reports/monthly-detail`, {
      params: {
        ...(groupId !== null ? { groupId } : {}),
        ...(deptId !== null ? { deptId } : {}),
        year,
        month,
        onlyAbnormal,
      },
    });
  },

  // 申请与审批（attendance:approval:read/write，服务层按范围与待办拦截）
  listApprovals(
    scope: 'mine' | 'pending' | 'all',
    page: number,
    size: number,
    month?: string,
  ): Promise<AttPage<Approval>> {
    return http.get<AttPage<Approval>>(`${BASE}/approvals`, {
      params: { scope, page, size, ...(month ? { month } : {}) },
    });
  },
  getApprovalDetail(id: number): Promise<ApprovalDetail> {
    return http.get<ApprovalDetail>(`${BASE}/approvals/${id}`);
  },
  submitApproval(payload: SubmitApprovalPayload): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals`, payload);
  },
  saveApprovalDraft(payload: SubmitApprovalPayload): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals/draft`, payload);
  },
  submitApprovalDraft(id: number): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals/${id}/submit-draft`);
  },
  approveApproval(id: number, comment?: string, taskId?: number): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals/${id}/approve`, { comment, taskId });
  },
  rejectApproval(id: number, comment?: string, taskId?: number): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals/${id}/reject`, { comment, taskId });
  },
  handleApproval(id: number, comment?: string, taskId?: number): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals/${id}/handle`, { comment, taskId });
  },
  cancelApproval(id: number): Promise<Approval> {
    return http.post<Approval>(`${BASE}/approvals/${id}/cancel`);
  },
  transferApproval(
    id: number,
    toUserId: number,
    comment?: string,
    taskId?: number,
  ): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/approvals/${id}/transfer`, {
      toUserId,
      comment,
      taskId,
    });
  },
  addSignApproval(
    id: number,
    userIds: number[],
    comment?: string,
    taskId?: number,
  ): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/approvals/${id}/add-sign`, {
      userIds,
      comment,
      taskId,
    });
  },
  returnApproval(
    id: number,
    targetNodeCode?: string,
    comment?: string,
    taskId?: number,
  ): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/approvals/${id}/return`, {
      targetNodeCode,
      comment,
      taskId,
    });
  },
  commentApproval(id: number, comment: string): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/approvals/${id}/comment`, { comment });
  },

  // 自选审批人节点（WarmFlow 版恒空）
  getFlowSelfSelectNodes(flowCode: string): Promise<Record<string, string>> {
    return http.get<Record<string, string>>(`${BASE}/approvals/self-select-nodes`, { params: { flowCode } });
  },

  // 假期类型（read 全角色供下拉 / write 超管+人事 / delete 仅超管）
  listLeaveTypes(enabledOnly = false): Promise<LeaveType[]> {
    return http.get<LeaveType[]>(`${BASE}/leave-types`, {
      params: enabledOnly ? { enabled: true } : undefined,
    });
  },
  createLeaveType(payload: SaveLeaveTypePayload): Promise<LeaveType> {
    return http.post<LeaveType>(`${BASE}/leave-types`, payload);
  },
  updateLeaveType(id: number, payload: SaveLeaveTypePayload): Promise<LeaveType> {
    return http.put<LeaveType>(`${BASE}/leave-types/${id}`, payload);
  },
  deleteLeaveType(id: number): Promise<void> {
    return http.delete<void>(`${BASE}/leave-types/${id}`);
  },

  // 假期余额（read 范围过滤 / write 仅超管重算）
  listLeaveBalances(year: number): Promise<LeaveBalanceRow[]> {
    return http.get<LeaveBalanceRow[]>(`${BASE}/leave-balances`, { params: { year } });
  },
  recalculateLeaveBalances(year: number): Promise<unknown> {
    return http.post<unknown>(`${BASE}/leave-balances/recalculate`, undefined, {
      params: { year },
    });
  },
  listHolidayBalances(year: number): Promise<HolidayBalanceRow[]> {
    return http.get<HolidayBalanceRow[]>(`${BASE}/holiday-balances`, { params: { year } });
  },
  recalculateHolidayBalances(year: number): Promise<unknown> {
    return http.post<unknown>(`${BASE}/holiday-balances/recalculate`, undefined, {
      params: { year },
    });
  },

  // 加班策略与转换
  listOvertimePolicies(): Promise<OvertimePolicyRow[]> {
    return http.get<OvertimePolicyRow[]>(`${BASE}/overtime-policies`);
  },
  getEffectiveOvertimePolicy(): Promise<{
    mode: string;
    ratioWeekday: number;
    ratioWeekend: number;
    ratioHoliday: number;
    source: string;
  }> {
    return http.get(`${BASE}/overtime-policies/effective`);
  },
  updateOvertimePolicy(
    groupId: number,
    payload: SaveOvertimePolicyPayload,
  ): Promise<Record<string, unknown>> {
    return http.put<Record<string, unknown>>(`${BASE}/overtime-policies/${groupId}`, payload);
  },
  listOvertimeConversions(status?: string): Promise<OvertimeConversionRow[]> {
    return http.get<OvertimeConversionRow[]>(`${BASE}/overtime-conversions`, {
      params: status ? { status } : undefined,
    });
  },
  getOvertimeConversionByApproval(
    approvalId: number,
  ): Promise<OvertimeConversionRow | null> {
    return http.get<OvertimeConversionRow | null>(
      `${BASE}/overtime-conversions/by-approval/${approvalId}`,
    );
  },
  decideOvertimeConversion(
    id: number,
    payload: { mode: string; compOffOvertimeHours?: number; workOvertimeHours?: number },
  ): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(
      `${BASE}/overtime-conversions/${id}/decide`,
      payload,
    );
  },

  // 钉钉同步（read/sync 超管+人事，admin 仅超管）
  getDingTalkStatus(): Promise<DingTalkStatus> {
    return http.get<DingTalkStatus>(`${BASE}/dingtalk/status`);
  },
  syncDingTalkPeople(groupId?: string): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/dingtalk/sync-people`, undefined, {
      params: groupId ? { groupId } : undefined,
    });
  },
  syncDingTalkAttendance(
    start: string,
    end: string,
    dept?: string,
  ): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/dingtalk/sync-attendance`, undefined, {
      params: { start, end, ...(dept ? { dept } : {}) },
    });
  },
  listDingTalkSyncRuns(page: number, size: number): Promise<AttPage<SyncRun>> {
    return http.get<AttPage<SyncRun>>(`${BASE}/dingtalk/sync-runs`, { params: { page, size } });
  },
  syncDingTalkLeaveStatus(start: string, end: string): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/dingtalk/sync-leave-status`, undefined, {
      params: { start, end },
    });
  },
  pushDingTalkHolidayBalance(year: number): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(
      `${BASE}/dingtalk/holiday-balance/push`,
      undefined,
      { params: { year } },
    );
  },

  // 站内通知（仅本人）
  listNotifications(limit = 50): Promise<AttNotification[]> {
    return http.get<AttNotification[]>(`${BASE}/notifications`, { params: { limit } });
  },
  getNotificationUnreadCount(): Promise<{ unreadCount: number }> {
    return http.get<{ unreadCount: number }>(`${BASE}/notifications/unread-count`);
  },
  markNotificationRead(id: number): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/notifications/${id}/read`);
  },
  markAllNotificationsRead(): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>(`${BASE}/notifications/read-all`);
  },
};

/** 钉钉扫码登录公开接口（登录页用，无需先登录）。 */
export const attendanceDingTalkAuthApi = {
  getAuthorizeUrl(): Promise<Record<string, string>> {
    return http.get<Record<string, string>>('/public/attendance/dingtalk/oauth2/authorize-url');
  },
  exchangeLoginCode(code: string): Promise<Record<string, unknown>> {
    return http.post<Record<string, unknown>>('/public/attendance/dingtalk/oauth2/token', {
      code,
    });
  },
};
