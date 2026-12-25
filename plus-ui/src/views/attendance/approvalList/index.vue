<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  ArrowRightLeft,
  Check,
  ClipboardCheck,
  Eye,
  MessageSquare,
  Plus,
  RefreshCw,
  Send,
  Undo2,
  UserPlus,
  X,
} from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import { useAuthStore } from '@/stores/auth';
import type {
  Approval,
  ApprovalCurrentTask,
  ApprovalDetail,
  AttEmployee,
  LeaveType,
  OvertimeConversionRow,
  SubmitApprovalPayload,
  WorkCalendarDay,
} from '@/api/attendance/types';

defineOptions({ name: 'ApprovalListView' });

const { t } = useI18n();
const auth = useAuthStore();

type Scope = 'mine' | 'pending' | 'all';
type ActionMode = 'approve' | 'reject' | 'handle' | 'transfer' | 'add-sign' | 'return';

const scope = ref<Scope>('mine');
const month = ref('');
const page = ref(1);
const size = ref(10);
const total = ref(0);
const rows = ref<Approval[]>([]);
const loading = ref(false);
const leaveTypesAll = ref<LeaveType[]>([]);
const leaveTypesEnabled = ref<LeaveType[]>([]);
const employees = ref<AttEmployee[]>([]);

const monthOptions = computed(() => {
  const options: Array<{ value: string; label: string }> = [
    { value: '', label: t('attendance.approvals.allMonths') },
  ];
  const now = new Date();
  for (let i = 0; i < 12; i += 1) {
    const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
    const y = d.getFullYear();
    const m = d.getMonth() + 1;
    options.push({
      value: `${y}-${String(m).padStart(2, '0')}`,
      label: t('attendance.approvals.monthOption', { year: y, month: m }),
    });
  }
  return options;
});

const typeLabel = computed<Record<string, string>>(() => ({
  LEAVE: t('attendance.approvals.typeLeave'),
  OVERTIME: t('attendance.approvals.typeOvertime'),
  TRIP: t('attendance.approvals.typeTrip'),
  MAKEUP: t('attendance.approvals.typeMakeup'),
}));

const overtimeSubLabel = computed<Record<string, string>>(() => ({
  WEEKDAY: t('attendance.approvals.overtimeWeekday'),
  WEEKEND: t('attendance.approvals.overtimeWeekend'),
  HOLIDAY: t('attendance.approvals.overtimeHoliday'),
}));

const staticSubLabel = computed<Record<string, string>>(() => ({
  LOCAL: t('attendance.approvals.tripLocal'),
  REMOTE: t('attendance.approvals.tripRemote'),
  IN: t('attendance.approvals.makeupIn'),
  OUT: t('attendance.approvals.makeupOut'),
}));

function subTypeLabel(row: Approval): string {
  if (!row.subType) return '-';
  if (row.type === 'LEAVE') {
    return leaveTypesAll.value.find((x) => x.code === row.subType)?.name ?? row.subType;
  }
  if (row.type === 'OVERTIME') return overtimeSubLabel.value[row.subType] ?? row.subType;
  return staticSubLabel.value[row.subType] ?? row.subType;
}

function isPending(row: Approval): boolean {
  return (row.status || '').startsWith('PENDING');
}

function statusLabel(row: Approval): string {
  if (row.status === 'DRAFT') return t('attendance.approvals.statusDraft');
  if (row.status === 'APPROVED') return t('attendance.approvals.statusApproved');
  if (row.status === 'REJECTED') return t('attendance.approvals.statusRejected');
  if (row.status === 'CANCELLED') return t('attendance.approvals.statusCancelled');
  if (isPending(row)) {
    return row.currentStepName
      ? t('attendance.approvals.statusPendingStep', { step: row.currentStepName })
      : t('attendance.approvals.statusPending');
  }
  return row.status || '-';
}

function statusTag(row: Approval): 'success' | 'danger' | 'warning' | 'info' {
  if (row.status === 'APPROVED') return 'success';
  if (row.status === 'REJECTED') return 'danger';
  if (isPending(row)) return 'warning';
  return 'info';
}

/** 后端 LocalDateTime ISO 字符串展示：截取到分钟，不经 Date 转换避免时区偏移。 */
function fmtDateTime(value: string | null | undefined): string {
  if (!value) return '-';
  return value.slice(0, 16).replace('T', ' ');
}

function fmtRange(row: Approval): string {
  if (row.type === 'MAKEUP' && row.makeupDate) {
    return `${row.makeupDate} ${(row.punchTime || '').slice(0, 5)}`.trim();
  }
  if (!row.startTime && !row.endTime) return '-';
  return `${fmtDateTime(row.startTime)} ~ ${fmtDateTime(row.endTime)}`;
}

async function load(): Promise<void> {
  loading.value = true;
  try {
    const result = await attendanceApi.listApprovals(scope.value, page.value, size.value, month.value || undefined);
    rows.value = result.records ?? [];
    total.value = result.total ?? 0;
  } finally {
    loading.value = false;
  }
}

function onScopeChange(): void {
  page.value = 1;
  void load();
}

function onFilterChange(): void {
  page.value = 1;
  void load();
}

async function loadLeaveTypes(): Promise<void> {
  const [all, enabled] = await Promise.all([
    attendanceApi.listLeaveTypes(false).catch(() => [] as LeaveType[]),
    attendanceApi.listLeaveTypes(true).catch(() => [] as LeaveType[]),
  ]);
  leaveTypesAll.value = all;
  leaveTypesEnabled.value = enabled;
}

async function ensureEmployees(): Promise<void> {
  if (employees.value.length) return;
  employees.value = await attendanceApi.listEmployees().catch(() => [] as AttEmployee[]);
}

/** 可选办理人：已关联平台账号（iamUserId）的员工，selectedApprovers/转交/加签都传平台 userId。 */
const userOptions = computed(() =>
  employees.value
    .filter((e) => e.iamUserId !== null)
    .map((e) => ({
      value: e.iamUserId as number,
      label: e.deptName ? `${e.name} (${e.deptName})` : e.name,
    })),
);

async function handleSubmitDraft(row: Approval): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t('attendance.approvals.submitDraftConfirm'),
      t('attendance.approvals.submitDraft'),
      { type: 'warning', confirmButtonText: t('common.confirm'), cancelButtonText: t('common.cancel') },
    );
  } catch {
    return;
  }
  await attendanceApi.submitApprovalDraft(row.id);
  ElMessage.success(t('attendance.approvals.submitDraftSuccess'));
  await load();
}

async function handleCancel(row: Approval): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t('attendance.approvals.cancelConfirm', { type: typeLabel.value[row.type] ?? row.type }),
      t('attendance.approvals.cancelAction'),
      { type: 'warning', confirmButtonText: t('common.confirm'), cancelButtonText: t('common.cancel') },
    );
  } catch {
    return;
  }
  await attendanceApi.cancelApproval(row.id);
  ElMessage.success(t('attendance.approvals.cancelSuccess'));
  await load();
  if (detailVisible.value && detail.value?.approval.id === row.id) {
    await loadDetail(row.id);
  }
}

/* ================= 新建申请 ================= */

const dialogVisible = ref(false);
const submitting = ref(false);
const form = reactive({
  type: 'LEAVE',
  subType: '',
  range: [] as string[],
  durationHours: 8,
  reason: '',
  makeupDate: '',
  punchTime: '',
});
const selfSelectNodes = ref<Record<string, string>>({});
const selfSelected = ref<Record<string, number | undefined>>({});
const overtimeCalendar = ref<Record<string, WorkCalendarDay>>({});
const overtimePolicy = ref<{
  mode: string;
  ratioWeekday: number;
  ratioWeekend: number;
  ratioHoliday: number;
  source: string;
} | null>(null);

const subTypeOptions = computed<Array<{ value: string; label: string }>>(() => {
  if (form.type === 'LEAVE') {
    return leaveTypesEnabled.value.map((x) => ({ value: x.code, label: x.name }));
  }
  if (form.type === 'TRIP') {
    return [
      { value: 'LOCAL', label: t('attendance.approvals.tripLocal') },
      { value: 'REMOTE', label: t('attendance.approvals.tripRemote') },
    ];
  }
  if (form.type === 'MAKEUP') {
    return [
      { value: 'IN', label: t('attendance.approvals.makeupIn') },
      { value: 'OUT', label: t('attendance.approvals.makeupOut') },
    ];
  }
  return [];
});

function flowCodeOfForm(): string {
  if (form.type === 'LEAVE') {
    return leaveTypesEnabled.value.find((x) => x.code === form.subType)?.flowCode || 'leave-approval';
  }
  const map: Record<string, string> = {
    OVERTIME: 'overtime-approval',
    TRIP: 'trip-approval',
    MAKEUP: 'makeup-approval',
  };
  return map[form.type] ?? 'leave-approval';
}

async function loadSelfSelect(): Promise<void> {
  try {
    selfSelectNodes.value = await attendanceApi.getFlowSelfSelectNodes(flowCodeOfForm());
  } catch {
    selfSelectNodes.value = {};
  }
  selfSelected.value = {};
  if (Object.keys(selfSelectNodes.value).length) await ensureEmployees();
}

/** 加班子类型预判（与原前端一致）：法定日→节假日，休息日→周末，其余→工作日；后端以日历为准。 */
const overtimeJudged = computed<{ value: string; label: string } | null>(() => {
  const start = form.range?.[0];
  if (!start) return null;
  const date = start.slice(0, 10);
  const ex = overtimeCalendar.value[date];
  if (ex?.statutory) {
    return { value: 'HOLIDAY', label: t('attendance.approvals.overtimeJudgedHoliday', { name: ex.name }) };
  }
  const rest = ex ? ex.dayType !== 'ADJUSTED_WORKDAY' : [0, 6].includes(new Date(`${date}T00:00:00`).getDay());
  if (rest) {
    return {
      value: 'WEEKEND',
      label: ex
        ? t('attendance.approvals.overtimeJudgedRest', { name: ex.name })
        : t('attendance.approvals.overtimeWeekend'),
    };
  }
  return {
    value: 'WEEKDAY',
    label: ex ? t('attendance.approvals.overtimeJudgedAdjusted') : t('attendance.approvals.overtimeWeekday'),
  };
});

const overtimeModeLabel = computed<Record<string, string>>(() => ({
  AUTO_COMP_OFF: t('attendance.groups.modeAutoCompOff'),
  AUTO_WORK_HOURS: t('attendance.groups.modeAutoWorkHours'),
  MANUAL: t('attendance.groups.modeManual'),
}));

const overtimeEstimate = computed<string>(() => {
  const policy = overtimePolicy.value;
  if (!policy) return '';
  const judged = overtimeJudged.value?.value ?? 'WEEKDAY';
  const ratio =
    judged === 'HOLIDAY' ? policy.ratioHoliday : judged === 'WEEKEND' ? policy.ratioWeekend : policy.ratioWeekday;
  const converted = Math.round(form.durationHours * ratio * 10) / 10;
  return t('attendance.approvals.overtimeEstimate', {
    mode: overtimeModeLabel.value[policy.mode] ?? policy.mode,
    ratio,
    hours: form.durationHours,
    converted,
  });
});

async function loadOvertimeCalendar(): Promise<void> {
  const start = form.range?.[0];
  if (!start) {
    overtimeCalendar.value = {};
    return;
  }
  const [y, m] = start.slice(0, 7).split('-').map(Number);
  overtimeCalendar.value = await attendanceApi.getWorkCalendarMonth(y, m).catch(() => ({}));
}

function onRangeChange(): void {
  void loadOvertimeCalendar();
  const [s, e] = form.range ?? [];
  if (!s || !e) return;
  const hours = (new Date(e).getTime() - new Date(s).getTime()) / 3600000;
  form.durationHours = Math.max(0, Math.round(hours * 10) / 10);
}

function resetForm(): void {
  form.type = 'LEAVE';
  form.subType = leaveTypesEnabled.value[0]?.code ?? '';
  form.range = [];
  form.durationHours = 8;
  form.reason = '';
  form.makeupDate = '';
  form.punchTime = '';
  overtimeCalendar.value = {};
}

async function openCreate(): Promise<void> {
  resetForm();
  dialogVisible.value = true;
  void loadSelfSelect();
  overtimePolicy.value = await attendanceApi.getEffectiveOvertimePolicy().catch(() => null);
}

function onTypeChange(): void {
  form.subType = subTypeOptions.value[0]?.value ?? '';
  if (form.type === 'MAKEUP') form.durationHours = 0;
  void loadOvertimeCalendar();
  void loadSelfSelect();
}

function onSubTypeChange(): void {
  if (form.type === 'LEAVE') void loadSelfSelect();
}

function buildPayload(): SubmitApprovalPayload {
  const payload: SubmitApprovalPayload = {
    type: form.type,
    subType: form.type === 'OVERTIME' ? (overtimeJudged.value?.value ?? null) : form.subType || null,
    durationHours: form.type === 'MAKEUP' ? 0 : Number(form.durationHours) || 0,
    reason: form.reason.trim() || null,
  };
  if (form.type === 'MAKEUP') {
    payload.makeupDate = form.makeupDate || null;
    payload.punchTime = form.punchTime || null;
    if (form.makeupDate && form.punchTime) {
      const moment = `${form.makeupDate}T${form.punchTime}`;
      payload.startTime = moment;
      payload.endTime = moment;
    }
  } else if (form.range?.length === 2) {
    payload.startTime = form.range[0];
    payload.endTime = form.range[1];
  }
  const selected: Record<string, number> = {};
  for (const code of Object.keys(selfSelectNodes.value)) {
    const userId = selfSelected.value[code];
    if (userId) selected[code] = userId;
  }
  if (Object.keys(selected).length) payload.selectedApprovers = selected;
  return payload;
}

function validateForm(forSubmit: boolean): boolean {
  if (!forSubmit) return true;
  if (form.type === 'MAKEUP') {
    if (!form.makeupDate || !form.punchTime) {
      ElMessage.warning(t('attendance.approvals.makeupRequired'));
      return false;
    }
  } else if (form.range?.length !== 2) {
    ElMessage.warning(t('attendance.approvals.rangeRequired'));
    return false;
  }
  if (form.type === 'LEAVE' && !form.subType) {
    ElMessage.warning(t('attendance.approvals.leaveTypeRequired'));
    return false;
  }
  if (!form.reason.trim()) {
    ElMessage.warning(t('attendance.approvals.reasonRequired'));
    return false;
  }
  for (const [code, name] of Object.entries(selfSelectNodes.value)) {
    if (!selfSelected.value[code]) {
      ElMessage.warning(t('attendance.approvals.selfSelectRequired', { name }));
      return false;
    }
  }
  return true;
}

async function handleCreate(forSubmit: boolean): Promise<void> {
  if (!validateForm(forSubmit)) return;
  submitting.value = true;
  try {
    if (forSubmit) {
      await attendanceApi.submitApproval(buildPayload());
      ElMessage.success(t('attendance.approvals.submitSuccess'));
    } else {
      await attendanceApi.saveApprovalDraft(buildPayload());
      ElMessage.success(t('attendance.approvals.draftSaved'));
    }
    dialogVisible.value = false;
    scope.value = 'mine';
    page.value = 1;
    await load();
  } finally {
    submitting.value = false;
  }
}

/* ================= 详情抽屉与审批操作 ================= */

const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<ApprovalDetail | null>(null);
const detailScope = ref<Scope>('mine');
const conversion = ref<OvertimeConversionRow | null>(null);
const commentText = ref('');
const commenting = ref(false);

async function loadDetail(id: number): Promise<void> {
  detailLoading.value = true;
  try {
    detail.value = await attendanceApi.getApprovalDetail(id);
    conversion.value =
      detail.value.approval.type === 'OVERTIME'
        ? await attendanceApi.getOvertimeConversionByApproval(id).catch(() => null)
        : null;
  } finally {
    detailLoading.value = false;
  }
}

async function openDetail(row: Approval): Promise<void> {
  detailScope.value = scope.value;
  detailVisible.value = true;
  detail.value = null;
  conversion.value = null;
  commentText.value = '';
  await loadDetail(row.id);
}

const myUserId = computed(() => auth.subject?.userId ?? null);

/** 当前用户待办：handlers 含本人优先；拿不准（无本人命中）时 pending 页签进入则回落首个待办，后端拦截。 */
const activeTask = computed<ApprovalCurrentTask | null>(() => {
  const tasks = detail.value?.currentTasks ?? [];
  if (!tasks.length) return null;
  const mine = tasks.find((task) => task.handlers.some((h) => h.userId === myUserId.value));
  if (mine) return mine;
  return detailScope.value === 'pending' ? tasks[0] : null;
});

const isHandlerTask = computed(
  () => activeTask.value?.kind === 'HANDLER' || (activeTask.value?.approvalType ?? 'MANUAL') !== 'MANUAL',
);

const conversionModeLabel = computed<Record<string, string>>(() => ({
  COMP_OFF: t('attendance.approvals.conversionCompOff'),
  WORK_HOURS: t('attendance.approvals.conversionWorkHours'),
  AUTO_COMP_OFF: t('attendance.groups.modeAutoCompOff'),
  AUTO_WORK_HOURS: t('attendance.groups.modeAutoWorkHours'),
  MANUAL: t('attendance.groups.modeManual'),
}));

const conversionStatusLabel = computed<Record<string, string>>(() => ({
  PENDING: t('attendance.approvals.conversionPending'),
  DECIDED: t('attendance.approvals.conversionDecided'),
  APPLIED: t('attendance.approvals.conversionApplied'),
  EXPIRED: t('attendance.approvals.conversionExpired'),
}));

const decisionLabel = computed<Record<string, string>>(() => ({
  APPROVED: t('attendance.approvals.statusApproved'),
  REJECTED: t('attendance.approvals.statusRejected'),
  HANDLED: t('attendance.approvals.decisionHandled'),
  TRANSFERRED: t('attendance.approvals.decisionTransferred'),
  RETURNED: t('attendance.approvals.decisionReturned'),
  ADD_SIGNED: t('attendance.approvals.decisionAddSigned'),
  SUBMITTED: t('attendance.approvals.decisionSubmitted'),
  CANCELLED: t('attendance.approvals.statusCancelled'),
  AUTO: t('attendance.approvals.decisionAuto'),
}));

async function handleComment(): Promise<void> {
  if (!detail.value || !commentText.value.trim()) {
    ElMessage.warning(t('attendance.approvals.commentRequired'));
    return;
  }
  commenting.value = true;
  try {
    await attendanceApi.commentApproval(detail.value.approval.id, commentText.value.trim());
    ElMessage.success(t('attendance.approvals.commentSuccess'));
    commentText.value = '';
    await loadDetail(detail.value.approval.id);
  } finally {
    commenting.value = false;
  }
}

const actionVisible = ref(false);
const actionSaving = ref(false);
const action = reactive({
  mode: 'approve' as ActionMode,
  comment: '',
  transferUserId: undefined as number | undefined,
  addSignUserIds: [] as number[],
  returnTarget: '',
});

const actionTitle = computed(() => {
  const map: Record<ActionMode, string> = {
    approve: t('attendance.approvals.actionApprove'),
    reject: t('attendance.approvals.actionReject'),
    handle: t('attendance.approvals.actionHandle'),
    transfer: t('attendance.approvals.actionTransfer'),
    'add-sign': t('attendance.approvals.actionAddSign'),
    return: t('attendance.approvals.actionReturn'),
  };
  return map[action.mode];
});

/** 意见必填口径照原前端：驳回默认必填（配置明确 false 才可选），通过仅配置要求时必填，退回必填。 */
const commentRequired = computed(() => {
  const buttons = activeTask.value?.buttons;
  if (action.mode === 'reject') return buttons?.rejectOpinionRequired !== false;
  if (action.mode === 'approve') return buttons?.approveOpinionRequired === true;
  if (action.mode === 'return') return true;
  return false;
});

const returnTargetOptions = computed<Array<{ value: string; label: string }>>(() => {
  const options: Array<{ value: string; label: string }> = [
    { value: '', label: t('attendance.approvals.returnPrevious') },
  ];
  const seen = new Set<string>();
  const rollback = activeTask.value?.rejectConfig?.rollbackNodeCode;
  if (rollback) {
    seen.add(rollback);
    options.push({
      value: rollback,
      label: t('attendance.approvals.returnRollbackNode', { code: rollback }),
    });
  }
  for (const h of detail.value?.history ?? []) {
    if (h.step && !seen.has(h.step)) {
      seen.add(h.step);
      options.push({ value: h.step, label: h.nodeName || h.step });
    }
  }
  return options;
});

async function openAction(mode: ActionMode): Promise<void> {
  action.mode = mode;
  action.comment = '';
  action.transferUserId = undefined;
  action.addSignUserIds = [];
  action.returnTarget = '';
  actionVisible.value = true;
  if (mode === 'transfer' || mode === 'add-sign') await ensureEmployees();
}

async function handleAction(): Promise<void> {
  if (!detail.value || !activeTask.value) return;
  if (commentRequired.value && !action.comment.trim()) {
    ElMessage.warning(t('attendance.approvals.opinionRequired'));
    return;
  }
  if (action.mode === 'transfer' && !action.transferUserId) {
    ElMessage.warning(t('attendance.approvals.transferRequired'));
    return;
  }
  if (action.mode === 'add-sign' && !action.addSignUserIds.length) {
    ElMessage.warning(t('attendance.approvals.addSignRequired'));
    return;
  }
  const id = detail.value.approval.id;
  const taskId = activeTask.value.taskId;
  const comment = action.comment.trim() || undefined;
  actionSaving.value = true;
  try {
    if (action.mode === 'approve') await attendanceApi.approveApproval(id, comment, taskId);
    else if (action.mode === 'reject') await attendanceApi.rejectApproval(id, comment, taskId);
    else if (action.mode === 'handle') await attendanceApi.handleApproval(id, comment, taskId);
    else if (action.mode === 'transfer') {
      await attendanceApi.transferApproval(id, action.transferUserId as number, comment, taskId);
    } else if (action.mode === 'add-sign') {
      await attendanceApi.addSignApproval(id, action.addSignUserIds, comment, taskId);
    } else {
      await attendanceApi.returnApproval(id, action.returnTarget || undefined, comment, taskId);
    }
    ElMessage.success(t('common.operationSuccess'));
    actionVisible.value = false;
    await Promise.all([load(), loadDetail(id)]);
  } finally {
    actionSaving.value = false;
  }
}

onMounted(() => {
  void loadLeaveTypes();
  void load();
});
</script>

<template>
  <div class="space-y-5">
    <section class="bf-page-header">
      <div>
        <div class="flex items-center gap-2.5">
          <ClipboardCheck class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.approvals.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.approvals.subtitle') }}
        </p>
      </div>
      <el-button v-has-permi="['attendance:approval:write']" type="primary" @click="openCreate">
        <Plus class="w-4 h-4 mr-1.5" />
        {{ t('attendance.approvals.createTitle') }}
      </el-button>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <el-tabs v-model="scope" class="approval-tabs" @tab-change="onScopeChange">
          <el-tab-pane :label="t('attendance.approvals.tabMine')" name="mine" />
          <el-tab-pane :label="t('attendance.approvals.tabPending')" name="pending" />
          <el-tab-pane :label="t('attendance.approvals.tabAll')" name="all" />
        </el-tabs>
        <span class="flex-1" />
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.scheduling.month') }}
        </span>
        <el-select v-model="month" class="!w-40" @change="onFilterChange">
          <el-option
            v-for="option in monthOptions"
            :key="option.value"
            :value="option.value"
            :label="option.label"
          />
        </el-select>
        <el-button @click="load">
          <RefreshCw class="w-4 h-4 mr-1.5" />
          {{ t('common.refresh') }}
        </el-button>
      </div>

      <el-table v-loading="loading" :data="rows" row-key="id" class="w-full">
        <el-table-column :label="t('attendance.approvals.applicant')" width="110">
          <template #default="{ row }">{{ row.applicantName || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.employees.department')" width="120">
          <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.approvals.type')" width="110">
          <template #default="{ row }">
            <el-tag effect="light">{{ typeLabel[row.type] ?? row.type }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.approvals.subType')" min-width="120">
          <template #default="{ row }">{{ subTypeLabel(row as any) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.approvals.range')" min-width="230">
          <template #default="{ row }">{{ fmtRange(row as any) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.approvals.duration')" width="110">
          <template #default="{ row }">
            {{ row.durationHours }} {{ t('attendance.hoursUnit') }}
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.approvals.reason')" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reason || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('common.status')" min-width="140">
          <template #default="{ row }">
            <el-tag :type="statusTag(row as any)" effect="light">{{ statusLabel(row as any) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.approvals.appliedAt')" width="160">
          <template #default="{ row }">{{ fmtDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row as any)">
              <Eye class="w-3.5 h-3.5 mr-1" />
              {{ t('attendance.approvals.detail') }}
            </el-button>
            <el-button
              v-if="row.status === 'DRAFT'"
              v-has-permi="['attendance:approval:write']"
              link
              type="primary"
              size="small"
              @click="handleSubmitDraft(row as any)"
            >
              <Send class="w-3.5 h-3.5 mr-1" />
              {{ t('attendance.approvals.submitDraft') }}
            </el-button>
            <el-button
              v-if="scope === 'mine' && isPending(row as any)"
              v-has-permi="['attendance:approval:write']"
              link
              type="danger"
              size="small"
              @click="handleCancel(row as any)"
            >
              <X class="w-3.5 h-3.5 mr-1" />
              {{ t('attendance.approvals.cancelAction') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!rows.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.approvals.empty') }}
      </p>

      <div class="flex justify-end">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @current-change="load"
          @size-change="onFilterChange"
        />
      </div>
    </section>

    <!-- 新建申请 -->
    <el-dialog
      v-model="dialogVisible"
      :title="t('attendance.approvals.createTitle')"
      width="580px"
      destroy-on-close
    >
      <el-form :model="form" label-position="top">
        <el-form-item :label="t('attendance.approvals.type')">
          <el-radio-group v-model="form.type" @change="onTypeChange">
            <el-radio-button value="LEAVE">{{ t('attendance.approvals.typeLeave') }}</el-radio-button>
            <el-radio-button value="OVERTIME">{{ t('attendance.approvals.typeOvertime') }}</el-radio-button>
            <el-radio-button value="TRIP">{{ t('attendance.approvals.typeTrip') }}</el-radio-button>
            <el-radio-button value="MAKEUP">{{ t('attendance.approvals.typeMakeup') }}</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item :label="t('attendance.approvals.subType')">
          <span v-if="form.type === 'OVERTIME'" class="text-sm" style="color: var(--bf-text-secondary);">
            {{
              overtimeJudged
                ? t('attendance.approvals.overtimeJudged', { label: overtimeJudged.label })
                : t('attendance.approvals.overtimeJudgeHint')
            }}
          </span>
          <el-select
            v-else
            v-model="form.subType"
            class="w-full"
            :placeholder="t('attendance.approvals.subTypePlaceholder')"
            @change="onSubTypeChange"
          >
            <el-option
              v-for="option in subTypeOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>

        <template v-if="form.type === 'MAKEUP'">
          <div class="grid grid-cols-2 gap-4">
            <el-form-item :label="t('attendance.approvals.makeupDate')">
              <el-date-picker
                v-model="form.makeupDate"
                type="date"
                value-format="YYYY-MM-DD"
                class="w-full"
                :placeholder="t('attendance.approvals.makeupDatePlaceholder')"
              />
            </el-form-item>
            <el-form-item :label="t('attendance.approvals.punchTime')">
              <el-time-picker
                v-model="form.punchTime"
                value-format="HH:mm:ss"
                format="HH:mm:ss"
                class="w-full"
                :placeholder="t('attendance.approvals.punchTimePlaceholder')"
              />
            </el-form-item>
          </div>
        </template>
        <template v-else>
          <el-form-item :label="t('attendance.approvals.range')">
            <el-date-picker
              v-model="form.range"
              type="datetimerange"
              value-format="YYYY-MM-DDTHH:mm:ss"
              class="w-full"
              :range-separator="t('attendance.approvals.rangeSeparator')"
              :start-placeholder="t('attendance.approvals.rangeStart')"
              :end-placeholder="t('attendance.approvals.rangeEnd')"
              @change="onRangeChange"
            />
          </el-form-item>
          <el-form-item :label="t('attendance.approvals.duration')">
            <el-input-number
              v-model="form.durationHours"
              :min="0"
              :step="0.5"
              :precision="1"
              class="!w-40"
            />
            <span class="text-xs ml-2" style="color: var(--bf-text-muted);">
              {{ t('attendance.approvals.durationHint') }}
            </span>
          </el-form-item>
          <el-alert
            v-if="form.type === 'OVERTIME' && overtimeEstimate"
            type="info"
            :closable="false"
            class="mb-4"
            :title="overtimeEstimate"
          />
        </template>

        <el-form-item
          v-for="(name, code) in selfSelectNodes"
          :key="code"
          :label="t('attendance.approvals.selfSelectLabel', { name })"
        >
          <el-select
            v-model="selfSelected[code]"
            class="w-full"
            filterable
            :placeholder="t('attendance.approvals.selfSelectPlaceholder')"
          >
            <el-option
              v-for="option in userOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>

        <el-form-item :label="t('attendance.approvals.reason')">
          <el-input
            v-model="form.reason"
            type="textarea"
            :rows="3"
            :placeholder="t('attendance.approvals.reasonPlaceholder')"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button :loading="submitting" @click="handleCreate(false)">
          {{ t('attendance.approvals.saveDraft') }}
        </el-button>
        <el-button type="primary" :loading="submitting" @click="handleCreate(true)">
          {{ t('attendance.approvals.submit') }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 申请详情 -->
    <el-drawer
      v-model="detailVisible"
      :title="t('attendance.approvals.detailTitle')"
      size="560px"
      destroy-on-close
    >
      <div v-loading="detailLoading" class="space-y-5">
        <template v-if="detail">
          <el-descriptions :column="2" border>
            <el-descriptions-item :label="t('attendance.approvals.applicant')">
              {{ detail.approval.applicantName || '-' }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.employees.department')">
              {{ detail.approval.deptName || t('attendance.noDept') }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.approvals.type')">
              {{ typeLabel[detail.approval.type] ?? detail.approval.type }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.approvals.subType')">
              {{ subTypeLabel(detail.approval) }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.approvals.range')" :span="2">
              {{ fmtRange(detail.approval) }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.approvals.duration')">
              {{ detail.approval.durationHours }} {{ t('attendance.hoursUnit') }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('common.status')">
              <el-tag :type="statusTag(detail.approval)" effect="light">
                {{ statusLabel(detail.approval) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.approvals.reason')" :span="2">
              {{ detail.approval.reason || '-' }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('attendance.approvals.appliedAt')" :span="2">
              {{ fmtDateTime(detail.approval.createdAt) }}
            </el-descriptions-item>
          </el-descriptions>

          <!-- 审批操作区 -->
          <section
            v-if="activeTask && isPending(detail.approval)"
            class="rounded-lg border p-4 space-y-3"
            style="border-color: var(--bf-border);"
          >
            <h3 class="text-sm font-semibold">{{ t('attendance.approvals.actionArea') }}</h3>
            <div class="flex flex-wrap gap-2">
              <template v-if="isHandlerTask">
                <el-button
                  v-has-permi="['attendance:approval:write']"
                  type="primary"
                  size="small"
                  @click="openAction('handle')"
                >
                  <Check class="w-3.5 h-3.5 mr-1" />
                  {{ t('attendance.approvals.handle') }}
                </el-button>
              </template>
              <template v-else>
                <el-button
                  v-has-permi="['attendance:approval:write']"
                  type="primary"
                  size="small"
                  @click="openAction('approve')"
                >
                  <Check class="w-3.5 h-3.5 mr-1" />
                  {{ t('attendance.approvals.approve') }}
                </el-button>
                <el-button
                  v-has-permi="['attendance:approval:write']"
                  type="danger"
                  size="small"
                  @click="openAction('reject')"
                >
                  <X class="w-3.5 h-3.5 mr-1" />
                  {{ t('attendance.approvals.reject') }}
                </el-button>
              </template>
              <el-button
                v-if="activeTask.advanced?.allowTransfer !== false"
                v-has-permi="['attendance:approval:write']"
                size="small"
                @click="openAction('transfer')"
              >
                <ArrowRightLeft class="w-3.5 h-3.5 mr-1" />
                {{ t('attendance.approvals.transfer') }}
              </el-button>
              <el-button
                v-if="activeTask.advanced?.allowAddSign"
                v-has-permi="['attendance:approval:write']"
                size="small"
                @click="openAction('add-sign')"
              >
                <UserPlus class="w-3.5 h-3.5 mr-1" />
                {{ t('attendance.approvals.addSign') }}
              </el-button>
              <el-button
                v-if="activeTask.advanced?.allowReturn"
                v-has-permi="['attendance:approval:write']"
                size="small"
                @click="openAction('return')"
              >
                <Undo2 class="w-3.5 h-3.5 mr-1" />
                {{ t('attendance.approvals.return') }}
              </el-button>
            </div>
          </section>

          <!-- 当前待办 -->
          <section v-if="detail.currentTasks.length" class="space-y-2">
            <h3 class="text-sm font-semibold">{{ t('attendance.approvals.currentTasks') }}</h3>
            <div
              v-for="task in detail.currentTasks"
              :key="task.taskId"
              class="rounded-lg border p-3 space-y-1"
              style="border-color: var(--bf-border);"
            >
              <div class="flex flex-wrap items-center gap-2">
                <el-tag :type="task.kind === 'HANDLER' ? 'warning' : 'primary'" effect="light">
                  {{
                    task.kind === 'HANDLER'
                      ? t('attendance.approvals.taskKindHandler')
                      : t('attendance.approvals.taskKindApprover')
                  }}
                </el-tag>
                <span class="text-sm font-medium">{{ task.nodeName || task.nodeCode }}</span>
                <el-tag v-if="task.approvalType" type="info" effect="light">
                  {{ task.approvalType }}
                </el-tag>
              </div>
              <p class="text-sm" style="color: var(--bf-text-secondary);">
                {{ t('attendance.approvals.handlers') }}:
                {{ task.handlers.map((h) => h.name).join(', ') || t('attendance.approvals.noHandlers') }}
              </p>
              <p v-if="task.autoSummary" class="text-sm" style="color: var(--bf-text-muted);">
                {{ task.autoSummary }}
              </p>
            </div>
          </section>

          <!-- 加班转换结果 -->
          <section v-if="detail.approval.type === 'OVERTIME'" class="space-y-2">
            <h3 class="text-sm font-semibold">{{ t('attendance.approvals.conversion') }}</h3>
            <el-descriptions v-if="conversion" :column="2" border>
              <el-descriptions-item :label="t('attendance.approvals.conversionMode')">
                {{ conversion.mode ? (conversionModeLabel[conversion.mode] ?? conversion.mode) : '-' }}
              </el-descriptions-item>
              <el-descriptions-item :label="t('common.status')">
                {{ conversionStatusLabel[conversion.status] ?? conversion.status }}
              </el-descriptions-item>
              <el-descriptions-item :label="t('attendance.approvals.conversionCompOffHours')">
                {{ conversion.compOffHours ?? '-' }} {{ t('attendance.hoursUnit') }}
              </el-descriptions-item>
              <el-descriptions-item :label="t('attendance.approvals.conversionWorkHoursLabel')">
                {{ conversion.workHours ?? '-' }} {{ t('attendance.hoursUnit') }}
              </el-descriptions-item>
              <el-descriptions-item :label="t('attendance.approvals.conversionRatio')">
                {{ conversion.ratioApplied ?? '-' }}
              </el-descriptions-item>
              <el-descriptions-item :label="t('attendance.approvals.conversionExpires')">
                {{ conversion.expiresAt ? conversion.expiresAt.slice(0, 10) : '-' }}
              </el-descriptions-item>
            </el-descriptions>
            <p v-else class="text-sm" style="color: var(--bf-text-muted);">
              {{ t('attendance.approvals.conversionEmpty') }}
            </p>
          </section>

          <!-- 抄送 -->
          <section v-if="detail.ccNodes.length" class="space-y-2">
            <h3 class="text-sm font-semibold">{{ t('attendance.approvals.cc') }}</h3>
            <p
              v-for="cc in detail.ccNodes"
              :key="cc.name || ''"
              class="text-sm"
              style="color: var(--bf-text-secondary);"
            >
              {{ cc.name }}<span v-if="cc.afterName"> ({{ cc.afterName }})</span>:
              {{ cc.userNames || '-' }}
            </p>
          </section>

          <!-- 审批进度 -->
          <section class="space-y-2">
            <h3 class="text-sm font-semibold">{{ t('attendance.approvals.history') }}</h3>
            <el-timeline v-if="detail.history.length">
              <el-timeline-item
                v-for="(h, index) in detail.history"
                :key="`${h.decidedAt || ''}-${h.step || ''}-${index}`"
                :timestamp="fmtDateTime(h.decidedAt)"
              >
                <span class="text-sm">
                  {{ h.nodeName || h.step || '-' }} · {{ h.approverName || '-' }}:
                  {{ h.decision ? (decisionLabel[h.decision] ?? h.decision) : '-' }}
                  <span v-if="h.comment" style="color: var(--bf-text-secondary);">— {{ h.comment }}</span>
                </span>
              </el-timeline-item>
            </el-timeline>
            <p v-else class="text-sm" style="color: var(--bf-text-muted);">
              {{ t('attendance.approvals.historyEmpty') }}
            </p>
          </section>

          <!-- 评论 -->
          <section class="space-y-3">
            <h3 class="text-sm font-semibold">{{ t('attendance.approvals.comments') }}</h3>
            <div v-for="c in detail.comments" :key="c.id" class="text-sm space-y-0.5">
              <p>
                <span class="font-medium">{{ c.operatorName || '-' }}</span>
                <span class="ml-2" style="color: var(--bf-text-muted);">
                  {{ fmtDateTime(c.createdAt) }}
                </span>
              </p>
              <p style="color: var(--bf-text-secondary);">{{ c.comment }}</p>
            </div>
            <p v-if="!detail.comments.length" class="text-sm" style="color: var(--bf-text-muted);">
              {{ t('attendance.approvals.commentsEmpty') }}
            </p>
            <div class="space-y-2">
              <el-input
                v-model="commentText"
                type="textarea"
                :rows="2"
                :placeholder="t('attendance.approvals.commentPlaceholder')"
              />
              <div class="flex justify-end">
                <el-button
                  v-has-permi="['attendance:approval:write']"
                  type="primary"
                  size="small"
                  :loading="commenting"
                  @click="handleComment"
                >
                  <MessageSquare class="w-3.5 h-3.5 mr-1" />
                  {{ t('attendance.approvals.commentSubmit') }}
                </el-button>
              </div>
            </div>
          </section>
        </template>
      </div>
    </el-drawer>

    <!-- 通过 / 驳回 / 办理 / 转交 / 加签 / 退回 -->
    <el-dialog v-model="actionVisible" :title="actionTitle" width="460px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item
          v-if="action.mode === 'transfer'"
          :label="t('attendance.approvals.transferTarget')"
        >
          <el-select
            v-model="action.transferUserId"
            class="w-full"
            filterable
            :placeholder="t('attendance.approvals.transferPlaceholder')"
          >
            <el-option
              v-for="option in userOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item
          v-if="action.mode === 'add-sign'"
          :label="t('attendance.approvals.addSignTarget')"
        >
          <el-select
            v-model="action.addSignUserIds"
            class="w-full"
            multiple
            filterable
            :placeholder="t('attendance.approvals.addSignPlaceholder')"
          >
            <el-option
              v-for="option in userOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item v-if="action.mode === 'return'" :label="t('attendance.approvals.returnTarget')">
          <el-select v-model="action.returnTarget" class="w-full">
            <el-option
              v-for="option in returnTargetOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('attendance.approvals.opinion')">
          <el-input
            v-model="action.comment"
            type="textarea"
            :rows="3"
            :placeholder="
              commentRequired
                ? t('attendance.approvals.opinionPlaceholderRequired')
                : t('attendance.approvals.opinionPlaceholder')
            "
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="actionVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button
          :type="action.mode === 'reject' ? 'danger' : 'primary'"
          :loading="actionSaving"
          @click="handleAction"
        >
          {{ t('common.confirm') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.approval-tabs :deep(.el-tabs__header) {
  margin-bottom: 0;
}
.approval-tabs :deep(.el-tabs__nav-wrap::after) {
  display: none;
}
</style>
