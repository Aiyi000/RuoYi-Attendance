/**
 * 考勤插件前端契约类型（阶段 3a：排班/班次/考勤组/员工/节假日历）。
 *
 * 字段严格对齐后端 bootfather-module-attendance 的 model/*View 与 *Command record：
 * LocalDate/LocalTime 以 ISO 字符串传输（yyyy-MM-dd / HH:mm:ss），id 为 number。
 */

/** 员工扩展档案视图（EmployeeView）。 */
export interface AttEmployee {
  id: number;
  iamUserId: number | null;
  name: string;
  deptId: number | null;
  deptName: string | null;
  dingtalkUserid: string | null;
  dingtalkUnionid: string | null;
  mobile: string | null;
  hireDate: string | null;
  groupId: number | null;
  groupName: string | null;
  sortOrder: number | null;
  status: string | null;
}

/** 员工档案保存命令（SaveEmployeeCommand，新建 id 为空）。 */
export interface SaveEmployeePayload {
  id?: number | null;
  iamUserId?: number | null;
  name: string;
  deptId?: number | null;
  dingtalkUserid?: string | null;
  dingtalkUnionid?: string | null;
  mobile?: string | null;
  hireDate?: string | null;
  groupId?: number | null;
  sortOrder?: number | null;
  status?: string | null;
}

/** 部门下拉选项（DepartmentOptionView，扁平表，前端自行拼树）。 */
export interface AttDepartmentOption {
  id: number;
  parentId: number;
  deptName: string;
  sortOrder: number | null;
}

/** 班次一段工作时间（ShiftView.SegmentView）。 */
export interface ShiftSegment {
  seq: number;
  startTime: string;
  endTime: string;
}

/** 班次视图（ShiftView）。 */
export interface AttShift {
  id: number;
  name: string;
  code: string;
  startTime: string | null;
  endTime: string | null;
  workHours: number | null;
  overnight: boolean | null;
  restMinutes: number | null;
  color: string | null;
  enabled: boolean | null;
  allDepartments: boolean | null;
  departmentIds: number[];
  segments: ShiftSegment[];
  remark: string | null;
}

/** 班次保存命令（SaveShiftCommand，工时/跨夜由服务端计算）。 */
export interface SaveShiftPayload {
  id?: number | null;
  name: string;
  code: string;
  startTime?: string | null;
  endTime?: string | null;
  restMinutes?: number | null;
  color?: string | null;
  enabled?: boolean | null;
  allDepartments?: boolean | null;
  departmentIds?: number[];
  segments?: Array<{ startTime: string; endTime: string }>;
  remark?: string | null;
}

/** 考勤组成员（GroupView.MemberView）。 */
export interface AttGroupMember {
  id: number;
  name: string;
  deptId: number | null;
  deptName: string | null;
}

/** 考勤组视图（GroupView，成员按当前用户数据范围过滤）。 */
export interface AttGroup {
  groupId: number;
  name: string;
  deptId: number | null;
  memberCount: number;
  members: AttGroupMember[];
  convertMode: string | null;
}

/** 考勤组下拉选项（GroupOptionView，groupId 为 null 表示未分组）。 */
export interface AttGroupOption {
  groupId: number | null;
  name: string;
  employeeCount: number;
}

/** 考勤组保存命令（SaveGroupCommand，编辑为改名+全量替换成员）。 */
export interface SaveGroupPayload {
  name: string;
  deptId?: number | null;
  memberIds: number[];
}

/** 节假日历例外日期（WorkCalendarDayView）。 */
export type WorkCalendarDayType = 'HOLIDAY' | 'ADJUSTED_WORKDAY' | 'COMPANY_HOLIDAY';

export interface WorkCalendarDay {
  id: number;
  calDate: string;
  dayType: WorkCalendarDayType | string;
  name: string;
  statutory: boolean;
  createdAt: string | null;
  updatedAt: string | null;
}

/** 节假日历保存命令（SaveWorkCalendarDayCommand）。 */
export interface SaveWorkCalendarDayPayload {
  id?: number | null;
  calDate: string;
  dayType: string;
  name: string;
  statutory?: boolean | null;
}

/** 月排班表员工行（MonthGridView.EmployeeRow）。 */
export interface MonthGridEmployee {
  id: number;
  name: string;
  deptId: number | null;
  deptName: string | null;
  groupId: number | null;
}

/** 月度排班表（MonthGridView，cells: employeeId -> 日期 -> shiftId）。 */
export interface MonthGrid {
  groupId: number | null;
  year: number;
  month: number;
  days: string[];
  employees: MonthGridEmployee[];
  shifts: AttShift[];
  cells: Record<string, Record<string, number>>;
}

/** 整月排班保存命令（SaveMonthGridCommand，groupId 为空=全部员工）。 */
export interface SaveMonthGridPayload {
  groupId: number | null;
  year: number;
  month: number;
  cells: Array<{ employeeId: number; date: string; shiftId: number | null }>;
}

/** 整月排班保存结果（SaveMonthGridResult）。 */
export interface SaveMonthGridResult {
  groupId: number | null;
  year: number;
  month: number;
  employees: number;
  schedules: number;
  changeCount: number;
  changes: Array<{
    employeeId: number;
    employeeName: string;
    deptName: string | null;
    date: string;
    oldShiftName: string | null;
    newShiftName: string | null;
  }>;
}

/* ================= 阶段 3b：核对/月报/审批/流程/假期加班/钉钉/通知 ================= */

/** MyBatis-Plus Page 形状（审批列表/同步台账后端直返 Page<T>，非平台 PageResult）。 */
export interface AttPage<T> {
  records: T[];
  total: number;
  current: number;
  size: number;
  pages: number;
}

/** 逐段核对结果（SegmentCheck.SegResult）。 */
export interface SegmentResult {
  label: string;
  expectedIn: string | null;
  expectedOut: string | null;
  actualIn: string | null;
  actualOut: string | null;
  normal: boolean;
  reason: string | null;
  hours: number;
}

/** 每日核对结果（DailyCheckView，status 仅 NORMAL/ABNORMAL）。 */
export interface DailyCheckRow {
  id: number | null;
  employeeId: number;
  employeeName: string;
  deptId: number | null;
  deptName: string | null;
  workDate: string;
  status: string;
  reason: string | null;
  scheduledHours: number | null;
  actualHours: number | null;
  segments: SegmentResult[];
}

/** 打卡记录（PunchView，punches 为当天全部打卡时刻 HH:mm:ss）。 */
export interface PunchRow {
  id: number | null;
  employeeId: number;
  employeeName: string;
  workDate: string;
  checkIn: string | null;
  checkOut: string | null;
  workHours: number | null;
  source: string | null;
  punches: string[];
}

/** 打卡手动录入（PunchCommand，同员工同日覆盖更新）。 */
export interface SavePunchPayload {
  employeeId: number;
  workDate: string;
  punches: string[];
  source?: string | null;
}

/** 月报部门汇总行（MonthlyReportView.DeptRow）。 */
export interface MonthlyDeptRow {
  deptId: number | null;
  deptName: string | null;
  employeeCount: number;
  scheduledHours: number;
  actualHours: number;
  convertedWorkHours: number;
  normalCount: number;
  abnormalCount: number;
  leaveHours: number;
  remainingAnnualLeaveHours: number;
}

/** 月报逐日格子（MonthlyReportView.Cell，status NORMAL/ABNORMAL/REST/PENDING）。 */
export interface MonthlyCell {
  date: string;
  shiftName: string | null;
  shiftStart: string | null;
  shiftEnd: string | null;
  scheduledHours: number;
  checkIn: string | null;
  checkOut: string | null;
  actualHours: number;
  status: string;
  mismatch: boolean;
  reason: string | null;
  segments: SegmentResult[];
}

/** 月报逐日明细员工行（汇总 + cells）。 */
export interface MonthlyEmployeeRow {
  employeeId: number;
  name: string;
  deptId: number | null;
  deptName: string | null;
  totalScheduledHours: number;
  totalActualHours: number;
  convertedWorkHours: number;
  normalCount: number;
  abnormalCount: number;
  lateCount: number;
  earlyCount: number;
  absentCount: number;
  leaveHours: number;
  remainingAnnualLeaveHours: number;
  cells: MonthlyCell[];
}

/** 月报逐日明细（MonthlyReportView.Detail，groupId=-1 表示未分组）。 */
export interface MonthlyDetail {
  groupId: number | null;
  deptId: number | null;
  year: number;
  month: number;
  days: string[];
  employees: MonthlyEmployeeRow[];
}

export type ApprovalType = 'LEAVE' | 'OVERTIME' | 'TRIP' | 'MAKEUP';

/** 审批申请单（domain.Approval，含 AuditableEntity 审计字段）。 */
export interface Approval {
  id: number;
  applicantId: number | null;
  applicantName: string | null;
  deptId: number | null;
  deptName: string | null;
  type: ApprovalType | string;
  subType: string | null;
  startTime: string | null;
  endTime: string | null;
  durationHours: number;
  reason: string | null;
  status: string;
  currentStep: string | null;
  leaveId: number | null;
  flowInstanceId: number | null;
  flowCode: string | null;
  makeupDate: string | null;
  punchTime: string | null;
  taskId: number | null;
  currentStepName: string | null;
  selectedApprovers: Record<string, number> | null;
  createdAt: string | null;
  updatedAt: string | null;
}

/** 提交/草稿申请入参（后端直接收 Approval 实体，只取业务字段）。 */
export interface SubmitApprovalPayload {
  type: string;
  subType?: string | null;
  startTime?: string | null;
  endTime?: string | null;
  durationHours?: number;
  reason?: string | null;
  makeupDate?: string | null;
  punchTime?: string | null;
  selectedApprovers?: Record<string, number> | null;
}

export interface ApprovalHistoryRow {
  step: string | null;
  nodeName: string | null;
  approverName: string | null;
  decision: string | null;
  comment: string | null;
  decidedAt: string | null;
}

export interface ApprovalCcNode {
  name: string | null;
  after: string | null;
  afterName: string | null;
  userNames: string | null;
}

export interface FlowFieldPermission {
  field: string;
  permission: string;
}

export interface ApprovalCurrentTask {
  taskId: number;
  nodeCode: string;
  nodeName: string | null;
  kind: string;
  approvalType: string;
  handlers: Array<{ userId: number; name: string }>;
  buttons?: FlowButtons | null;
  rejectConfig?: FlowRejectConfig | null;
  advanced?: FlowAdvanced | null;
  fieldPermissions?: FlowFieldPermission[] | null;
  autoSummary?: string | null;
}

export interface ApprovalComment {
  id: number;
  userId: number | null;
  operatorName: string | null;
  comment: string | null;
  createdAt: string | null;
}

/** 申请详情（GET /approvals/{id} 的 Map 形状）。 */
export interface ApprovalDetail {
  approval: Approval;
  history: ApprovalHistoryRow[];
  ccNodes: ApprovalCcNode[];
  currentTasks: ApprovalCurrentTask[];
  comments: ApprovalComment[];
  fieldPermissions: FlowFieldPermission[];
}

/* ---- 流程定制 DTO（workflow/Flow*Dto，字段与后端逐一对齐） ---- */

export interface FlowCondition {
  field: string;
  op: string;
  value: string | null;
  values: string[] | null;
}

export interface FlowConditionGroup {
  conditions: FlowCondition[] | null;
  groups: FlowConditionGroup[] | null;
}

export interface FlowButtons {
  approveOpinionRequired: boolean | null;
  rejectOpinionRequired: boolean | null;
  allowDraft: boolean | null;
  allowTransfer: boolean | null;
  allowAddSign: boolean | null;
  addSignCap: number | null;
}

export interface FlowRejectConfig {
  allowResubmit: boolean | null;
  rollbackNodeCode: string | null;
}

export interface FlowTimeout {
  enabled: boolean;
  duration: number;
  unit: string | null;
  action: string | null;
  remindCount: number | null;
  remindIntervalMinutes: number | null;
  jumpNodeCode: string | null;
}

export interface FlowAdvanced {
  allowTransfer: boolean | null;
  allowAddSign: boolean | null;
  addSignCap: number | null;
  allowReturn: boolean | null;
  allowComment: boolean | null;
  allowRecall: boolean | null;
  timeout: FlowTimeout | null;
}

export interface FlowBranch {
  id: string | null;
  name: string | null;
  groups: FlowConditionGroup[] | null;
  nodes: FlowStep[] | null;
  targetStepId: string | null;
  targetNodeCode: string | null;
}

export interface FlowConditionApprover {
  groups: FlowConditionGroup[] | null;
  step: FlowStep | null;
}

export interface FlowStep {
  id: string | null;
  nodeCode: string | null;
  kind: string;
  name: string | null;
  groupKey: string | null;
  ruleType: string | null;
  role: string | null;
  userIds: number[] | null;
  multiMode: string | null;
  ratioValue: number | null;
  countValue: number | null;
  deptLevel: number | null;
  deptLevelSkipSame: boolean | null;
  variableName: string | null;
  formField: string | null;
  approvalType: string | null;
  emptyHandler: string | null;
  allowEmptySubmit: boolean | null;
  conditionMode: string | null;
  conditionApprovers: FlowConditionApprover[] | null;
  fieldPermissions: FlowFieldPermission[] | null;
  buttons: FlowButtons | null;
  rejectConfig: FlowRejectConfig | null;
  advanced: FlowAdvanced | null;
  ccStage: string | null;
  message: Record<string, unknown> | null;
  email: Record<string, unknown> | null;
  card: Record<string, unknown> | null;
  data: Record<string, unknown> | null;
  script: { script: string | null; inputs: string[] | null; outputs: string[] | null } | null;
  subflow: Record<string, unknown> | null;
  connector: Record<string, unknown> | null;
  branches: FlowBranch[] | null;
}

export interface FlowInitiatorConfig {
  submitScope: string | null;
  submitRoles: string[] | null;
  submitUserIds: number[] | null;
  fieldPermissions: FlowFieldPermission[] | null;
}

export interface FlowAutoApproval {
  mergeInitiator: boolean;
  mergeAdjacent: boolean;
  dedupe: boolean;
}

export interface FlowDefinition {
  flowCode: string;
  flowName: string | null;
  type: string | null;
  definitionId: number | null;
  version: string | null;
  isPublish: number | null;
  hasDraft: boolean;
  draftDefinitionId: number | null;
  draftVersion: string | null;
  nodeCount: number;
  updatedAt: string | null;
  steps: FlowStep[];
  initiatorConfig: FlowInitiatorConfig | null;
  autoApproval: FlowAutoApproval | null;
  overtimeConvertMode: string | null;
  activityStatus: number | null;
  versionState: string | null;
}

export interface FlowVersion {
  definitionId: number;
  version: string | null;
  isPublish: number | null;
  activityStatus: number | null;
  versionState: string | null;
  createdAt: string | null;
  updatedAt: string | null;
}

/* ---- 假期 / 加班 ---- */

/** 假期类型（domain.LeaveType）。 */
export interface LeaveType {
  id: number;
  code: string;
  name: string;
  enabled: boolean;
  sortOrder: number;
  needBalance: boolean;
  annualQuotaHours: number | null;
  accrualRule: string | null;
  flowCode: string | null;
  needAttachment: boolean;
  expireRule: string | null;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface SaveLeaveTypePayload {
  code: string;
  name: string;
  enabled: boolean;
  sortOrder: number;
  needBalance: boolean;
  annualQuotaHours: number | null;
  accrualRule: string | null;
  flowCode: string | null;
  needAttachment: boolean;
  expireRule: string | null;
}

/** 通用假期余额行（GET /leave-balances 的 Map 形状）。 */
export interface LeaveBalanceRow {
  employeeId: number;
  userid: string | null;
  name: string;
  deptName: string | null;
  year: number;
  leaveTypeCode: string;
  leaveTypeName: string;
  totalHours: number;
  usedHours: number;
  remainingHours: number;
}

/** 年假余额行（GET /holiday-balances 的 Map 形状）。 */
export interface HolidayBalanceRow {
  employeeId: number;
  userid: string | null;
  name: string;
  deptName: string | null;
  year: number;
  annualTotal: number;
  annualUsed: number;
  annualRemaining: number;
  annualTotalDays: number;
  annualRemainingDays: number;
  sickUsed: number;
  personalUsed: number;
}

/** 加班策略行（GET /overtime-policies 的 Map 形状）。 */
export interface OvertimePolicyRow {
  groupId: number;
  groupName: string;
  deptName: string | null;
  convertMode: string;
  ratioWeekday: number;
  ratioWeekend: number;
  ratioHoliday: number;
}

export interface SaveOvertimePolicyPayload {
  convertMode: string;
  ratioWeekday: number;
  ratioWeekend: number;
  ratioHoliday: number;
}

/** 加班转换记录行（GET /overtime-conversions 的 Map 形状）。 */
export interface OvertimeConversionRow {
  id: number;
  approvalId: number | null;
  employeeId: number | null;
  employeeName: string | null;
  deptName: string | null;
  overtimeDate: string | null;
  overtimeHours: number;
  subType: string | null;
  mode: string | null;
  status: string;
  compOffHours: number | null;
  workHours: number | null;
  ratioApplied: number | null;
  decidedBy: number | null;
  decidedByName: string | null;
  decidedAt: string | null;
  expiresAt: string | null;
}

/* ---- 钉钉同步 / 通知 ---- */

export interface DingTalkStatus {
  mockMode: boolean;
  configured: boolean;
  provider: string;
  note: string;
}

/** 同步台账（domain.SyncRunEntity + 审计字段）。 */
export interface SyncRun {
  id: number;
  startDate: string | null;
  endDate: string | null;
  deptName: string | null;
  status: string;
  totalUsers: number | null;
  successCount: number | null;
  failCount: number | null;
  newRecords: number | null;
  updatedRecords: number | null;
  skippedUsers: number | null;
  errorMessage: string | null;
  durationMs: number | null;
  triggeredBy: string | null;
  operatorId: number | null;
  operatorName: string | null;
  createdAt: string | null;
  updatedAt: string | null;
}

/** 站内通知（domain.Notification + 审计字段）。 */
export interface AttNotification {
  id: number;
  userId: number | null;
  type: string | null;
  title: string | null;
  content: string | null;
  approvalId: number | null;
  readFlag: boolean | null;
  createdAt: string | null;
  updatedAt: string | null;
}
