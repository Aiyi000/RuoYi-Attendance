<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessageBox } from 'element-plus';
import { ArrowDown, ArrowUp, CalendarDays, GripVertical, RefreshCw } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import { useAuthStore } from '@/stores/auth';
import type {
  AttGroupOption,
  AttShift,
  MonthGridEmployee,
  WorkCalendarDay,
} from '@/api/attendance/types';
import { previewBatch, weekPairs, type BulkCell } from './scheduling/bulkScheduling';
import { insertEmployee } from './scheduling/employeeOrder';
import { useRowDrag } from './scheduling/useRowDrag';

defineOptions({ name: 'SchedulingView' });

const { t } = useI18n();
const authStore = useAuthStore();

/**
 * 排班写权限：attendance:schedule:write（超管+部门负责人种子）；
 * 人事兼任负责人时后端服务层仍拦截，前端同样只读，避免点了才报错。
 */
const isSuperAdmin = computed(() => authStore.hasRole('SUPER_ADMIN'));
const isHr = computed(() => authStore.hasRole('HR'));
const isStaff = computed(() => authStore.hasRole('STAFF_MEMBER'));
const canWrite = computed(
  () =>
    authStore.hasPermission('attendance:schedule:write') && !(isHr.value && !isSuperAdmin.value),
);
const canSeeAll = computed(() => isSuperAdmin.value || isHr.value);

const groups = ref<AttGroupOption[]>([]);
/** 考勤组选择：'all'=全部员工（后端 groupId 为空）；'-1'=未分组；其余数字字符串=具体组。 */
const groupKey = ref<string>('all');
const groupId = computed<number | null>(() =>
  groupKey.value === 'all' ? null : Number(groupKey.value),
);

function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}
const monthStr = ref(currentMonth());
const days = ref<string[]>([]);
const calendar = ref<Record<string, WorkCalendarDay>>({});
const employees = ref<MonthGridEmployee[]>([]);
const shifts = ref<AttShift[]>([]);
/** employeeId -> { date: shiftId }，无排班 = 休息。 */
const grid = ref<Record<number, Record<string, number>>>({});
const snapshot = ref('{}');
const msg = ref('');
const busy = ref('');
const gridViewport = ref<HTMLElement | null>(null);
const focusedCell = ref<string | null>(null);
const loadedScope = ref<{ group: string; month: string } | null>(null);
const canEdit = computed(() => canWrite.value && !busy.value);
const selected = ref<Set<string>>(new Set());
const rangeMode = ref(false);
const rangeStart = ref<string | null>(null);
const dragAnchor = ref<string | null>(null);
const dragging = ref(false);
const dragMoved = ref(false);
const lastAnchor = ref<string | null>(null);
const togglePending = ref<string | null>(null);
const popup = ref<{ visible: boolean; x: number; y: number; empId: number | null; date: string }>({
  visible: false,
  x: 0,
  y: 0,
  empId: null,
  date: '',
});
const popupElement = ref<HTMLElement | null>(null);
let popupTrigger: HTMLElement | null = null;

type BulkModeId = 'employee' | 'date' | 'selection' | 'week';
const bulkMode = ref<BulkModeId>('employee');
const bulkTools = ref<HTMLDetailsElement | null>(null);
const rowEmpId = ref<number | ''>('');
const rowShiftId = ref<number | '' | null>(null);
const rowStart = ref('');
const rowEnd = ref('');
const rowSkipRest = ref(true);
const colDate = ref('');
const colShiftId = ref<number | '' | null>(null);
const batchShiftId = ref<number | '' | null>(null);
const copyWeekStart = ref('');

const bulkModes = computed<Array<{ id: BulkModeId; label: string; hint: string }>>(() => [
  {
    id: 'employee',
    label: t('attendance.scheduling.modeEmployee'),
    hint: t('attendance.scheduling.modeEmployeeHint'),
  },
  {
    id: 'date',
    label: t('attendance.scheduling.modeDate'),
    hint: t('attendance.scheduling.modeDateHint'),
  },
  {
    id: 'selection',
    label: t('attendance.scheduling.modeSelection'),
    hint: t('attendance.scheduling.modeSelectionHint'),
  },
  {
    id: 'week',
    label: t('attendance.scheduling.modeWeek'),
    hint: t('attendance.scheduling.modeWeekHint'),
  },
]);
const bulkTool = computed(
  () => bulkModes.value.find((mode) => mode.id === bulkMode.value) ?? bulkModes.value[0],
);

const shiftsById = computed(() => {
  const map = new Map<number, AttShift>();
  for (const shift of shifts.value) map.set(shift.id, shift);
  return map;
});
/** 某员工可用班次：全部部门可用，或明确分配给了该员工所在部门（departmentIds 口径）。 */
function shiftsForEmp(empId: number | null): AttShift[] {
  const emp = employees.value.find((e) => e.id === empId);
  if (!emp) return shifts.value;
  return shifts.value.filter(
    (s) => s.allDepartments || (emp.deptId !== null && (s.departmentIds ?? []).includes(emp.deptId)),
  );
}
/** 一批部门都可用的班次（取交集）：批量工具下拉用。 */
function shiftsForDepts(deptIds: Array<number | null>): AttShift[] {
  const ids = [...new Set(deptIds.filter((id): id is number => id !== null))];
  if (!ids.length) return shifts.value;
  return shifts.value.filter(
    (s) => s.allDepartments || ids.every((id) => (s.departmentIds ?? []).includes(id)),
  );
}
const selectedEmps = computed(() => [
  ...new Set([...selected.value].map((key) => Number(key.split('|')[0]))),
]);
const batchShifts = computed(() =>
  shiftsForDepts(selectedEmps.value.map((id) => employees.value.find((e) => e.id === id)?.deptId ?? null)),
);
const rowShifts = computed(() => (rowEmpId.value ? shiftsForEmp(rowEmpId.value) : shifts.value));
const colShifts = computed(() => shiftsForDepts(employees.value.map((e) => e.deptId)));
const popupShifts = computed(() =>
  selected.value.size > 1 ? batchShifts.value : shiftsForEmp(popup.value.empId),
);

const savedRows = ref<MonthGridEmployee[]>([]);
const orderDirty = computed(() =>
  employees.value.some((emp, i) => emp.id !== savedRows.value[i]?.id),
);
const employeeById = computed(() => new Map(employees.value.map((e) => [e.id, e])));
const orderNeighbors = computed(() => {
  const result = new Map<number, { previous?: number; next?: number }>();
  const lastByDept = new Map<number | null, number>();
  for (const emp of employees.value) {
    const previous = lastByDept.get(emp.deptId);
    result.set(emp.id, { previous, next: undefined });
    if (previous !== undefined) {
      const prevEntry = result.get(previous);
      if (prevEntry) prevEntry.next = emp.id;
    }
    lastByDept.set(emp.deptId, emp.id);
  }
  return result;
});
const sameDepartment = (from: number, to: number): boolean =>
  employeeById.value.get(from)?.deptId === employeeById.value.get(to)?.deptId;
const {
  sourceId: dragEmpId,
  target: dropTarget,
  start: startRowDrag,
  move: moveRowDrag,
  finish: finishRowDrag,
  cancel: cancelRowDrag,
} = useRowDrag(gridViewport, sameDepartment, (from, drop) => {
  if (drop.allowed) moveEmployee(from, drop.id, drop.edge);
  else msg.value = t('attendance.scheduling.crossDeptOrder');
});

function moveEmployee(from: number, to: number, edge: 'before' | 'after'): void {
  if (!canEdit.value) return;
  const reordered = insertEmployee(employees.value, from, to, edge);
  if (reordered === employees.value) return;
  employees.value = reordered;
  msg.value = orderDirty.value
    ? t('attendance.scheduling.orderAdjusted')
    : t('attendance.scheduling.orderRestored');
}
function undoOrder(): void {
  employees.value = [...savedRows.value];
  msg.value = t('attendance.scheduling.orderUndone');
}
async function saveOrder(): Promise<void> {
  if (!canEdit.value || !orderDirty.value) return;
  busy.value = 'order';
  try {
    const all = await attendanceApi.listEmployees();
    const changedDeptIds = new Set(
      employees.value
        .filter((emp, i) => emp.id !== savedRows.value[i]?.id)
        .map((emp) => emp.deptId),
    );
    for (const deptId of changedDeptIds) {
      if (deptId === null) continue;
      const visible = employees.value.filter((emp) => emp.deptId === deptId);
      const visibleIds = new Set(visible.map((emp) => emp.id));
      // 考勤组只显示部分员工时，保留同部门其余员工在全局顺序中的位置
      const department = all.filter((emp) => emp.deptId === deptId);
      if (department.filter((emp) => visibleIds.has(emp.id)).length !== visible.length) {
        throw new Error(t('attendance.scheduling.orderListChanged'));
      }
      let index = 0;
      const employeeIds = department.map((emp) =>
        visibleIds.has(emp.id) ? (visible[index++] as MonthGridEmployee).id : emp.id,
      );
      await attendanceApi.reorderEmployees(deptId, employeeIds);
      let savedIndex = 0;
      savedRows.value = savedRows.value.map((emp) =>
        emp.deptId === deptId ? (visible[savedIndex++] as MonthGridEmployee) : emp,
      );
    }
    msg.value = t('attendance.scheduling.orderSaved');
  } catch (error) {
    msg.value = t('attendance.scheduling.orderSaveFailed', {
      message: error instanceof Error ? error.message : String(error),
    });
  } finally {
    busy.value = '';
  }
}

const dirty = computed(() => JSON.stringify(grid.value) !== snapshot.value);
const weekNames = computed(() => t('attendance.calendar.weekNames').split(','));
function fmtLocal(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}
function isWeekendDay(date: string): boolean {
  const day = new Date(`${date}T00:00:00`).getDay();
  return day === 0 || day === 6;
}
/** 休息日判定与后端 WorkCalendarService 一致：放假/公司假休、调休上班日不休、其余看周末。 */
function isRestDay(date: string): boolean {
  const ex = calendar.value[date];
  if (ex) return ex.dayType !== 'ADJUSTED_WORKDAY';
  return isWeekendDay(date);
}
const todayStr = fmtLocal(new Date());
const dayColumns = computed(() =>
  days.value.map((date) => {
    const ex = calendar.value[date];
    return {
      date,
      weekend: isRestDay(date),
      today: date === todayStr,
      week: weekNames.value[new Date(`${date}T00:00:00`).getDay()] ?? '',
      calName: ex ? (ex.dayType === 'ADJUSTED_WORKDAY' ? t('attendance.calendar.adjustedMark') : ex.name) : '',
      statutory: Boolean(ex?.statutory),
    };
  }),
);
function totalHours(empId: number): number {
  let total = 0;
  for (const shiftId of Object.values(grid.value[empId] ?? {})) {
    total += shiftsById.value.get(shiftId)?.workHours ?? 0;
  }
  return Math.round(total * 100) / 100;
}
const cellKey = (empId: number, date: string): string => `${empId}|${date}`;
function getShift(empId: number, date: string): number | null {
  return grid.value[empId]?.[date] ?? null;
}
function shiftLabelOf(shiftId: number | null): string {
  return shiftId ? (shiftsById.value.get(shiftId)?.name ?? '') : t('attendance.rest');
}
function markClean(): void {
  snapshot.value = JSON.stringify(grid.value);
}

async function loadGroups(): Promise<void> {
  const options = await attendanceApi.listGroupOptions();
  // 未分组选项 groupId=null 映射为后端 -1 口径（阶段 3b 后端已补显式参数）
  groups.value = options.map((option) =>
    option.groupId === null ? { ...option, groupId: -1 } : option,
  );
  if (groups.value.length && !groups.value.some((g) => String(g.groupId) === groupKey.value)) {
    // 部门负责人默认选第一个组；超管/人事停在「全部员工」，员工只看自己也用全部口径
    if (!canSeeAll.value && !isStaff.value) {
      groupKey.value = String(groups.value[0]?.groupId);
    } else if (groupKey.value !== 'all') {
      groupKey.value = 'all';
    }
  }
}

async function loadGrid(): Promise<void> {
  const [year, month] = monthStr.value.split('-').map(Number) as [number, number];
  const [data, cal] = await Promise.all([
    attendanceApi.getMonthGrid(groupId.value, year, month),
    attendanceApi.getWorkCalendarMonth(year, month).catch(() => ({})),
  ]);
  calendar.value = cal ?? {};
  days.value = data.days;
  employees.value = data.employees;
  shifts.value = data.shifts;
  const nextGrid: Record<number, Record<string, number>> = {};
  for (const emp of employees.value) nextGrid[emp.id] = {};
  for (const [empId, cells] of Object.entries(data.cells)) {
    const id = Number(empId);
    if (!nextGrid[id]) nextGrid[id] = {};
    for (const [date, shiftId] of Object.entries(cells)) {
      if (shiftId != null) (nextGrid[id] as Record<string, number>)[date] = shiftId;
    }
  }
  grid.value = nextGrid;
  selected.value = new Set();
  savedRows.value = [...employees.value];
  rowEmpId.value = '';
  rowShiftId.value = null;
  colShiftId.value = null;
  batchShiftId.value = null;
  focusedCell.value =
    employees.value.length && days.value.length
      ? cellKey((employees.value[0] as MonthGridEmployee).id, days.value[0] as string)
      : null;
  lastAnchor.value = null;
  rangeStart.value = null;
  loadedScope.value = { group: groupKey.value, month: monthStr.value };
  popup.value.visible = false;
  rowStart.value = days.value[0] ?? '';
  rowEnd.value = days.value[days.value.length - 1] ?? '';
  colDate.value = days.value[0] ?? '';
  copyWeekStart.value = copyWeeks.value[0] ?? '';
  markClean();
  msg.value = t('attendance.scheduling.loaded', {
    employees: data.employees.length,
    days: days.value.length,
    year,
    month,
  });
}

async function reload(options: { refreshGroups?: boolean } = {}): Promise<void> {
  if (busy.value) return;
  const restoreScope = (): void => {
    if (loadedScope.value) {
      groupKey.value = loadedScope.value.group;
      monthStr.value = loadedScope.value.month;
    }
  };
  if (dirty.value || orderDirty.value) {
    try {
      await ElMessageBox.confirm(t('attendance.scheduling.discardConfirm'), t('common.confirm'), {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      });
    } catch {
      restoreScope();
      return;
    }
  }
  if (!monthStr.value) {
    restoreScope();
    return;
  }
  cancelRowDrag();
  busy.value = 'load';
  try {
    if (options.refreshGroups) await loadGroups();
    await loadGrid();
    gridViewport.value?.scrollTo(0, 0);
  } catch (error) {
    restoreScope();
    msg.value = t('attendance.loadFailed', {
      message: error instanceof Error ? error.message : String(error),
    });
  } finally {
    busy.value = '';
  }
}

function jumpToDate(): void {
  const el = gridViewport.value;
  if (!el) return;
  const header = el.querySelector('[aria-current="date"]');
  const pinned = el.querySelector('.emp-col');
  const left =
    header && pinned
      ? el.scrollLeft + header.getBoundingClientRect().left - pinned.getBoundingClientRect().right
      : 0;
  el.scrollTo({
    left,
    behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
  });
}

function rectKeys(empId1: number, date1: string, empId2: number, date2: string): Set<string> {
  const empIds = employees.value.map((emp) => emp.id);
  const e1 = empIds.indexOf(empId1);
  const e2 = empIds.indexOf(empId2);
  const d1 = days.value.indexOf(date1);
  const d2 = days.value.indexOf(date2);
  const sel = new Set<string>();
  if (e1 < 0 || e2 < 0 || d1 < 0 || d2 < 0) return sel;
  for (let i = Math.min(e1, e2); i <= Math.max(e1, e2); i++) {
    for (let j = Math.min(d1, d2); j <= Math.max(d1, d2); j++) {
      sel.add(cellKey(empIds[i] as number, days.value[j] as string));
    }
  }
  return sel;
}

function openBatchPopup(empId: number | null, date: string, event?: MouseEvent): void {
  popupTrigger = event?.detail === 0 ? (event.currentTarget as HTMLElement) : null;
  const box = popupTrigger?.getBoundingClientRect();
  const x = box ? box.left : (event?.clientX ?? 16);
  const y = box ? box.bottom : (event?.clientY ?? 16);
  popup.value = {
    visible: true,
    x: Math.max(8, Math.min(x, window.innerWidth - 248)),
    y: Math.max(8, Math.min(y, window.innerHeight - 300)),
    empId,
    date,
  };
  if (popupTrigger) {
    void nextTick(() => popupElement.value?.querySelector('button')?.focus());
  }
}

function onCellClickRangeMode(empId: number, date: string, event: MouseEvent): void {
  const key = cellKey(empId, date);
  if (!rangeStart.value) {
    rangeStart.value = key;
    selected.value = new Set([key]);
    msg.value = t('attendance.scheduling.rangeStart');
    return;
  }
  const [sEmp, sDate] = rangeStart.value.split('|') as [string, string];
  selected.value = rectKeys(Number(sEmp), sDate, empId, date);
  rangeStart.value = null;
  msg.value = t('attendance.scheduling.selectedHint', { count: selected.value.size });
  openBatchPopup(empId, date, event);
}

function onCellMouseDown(empId: number, date: string, event: MouseEvent): void {
  if (!canEdit.value || event.button !== 0) return;
  if (rangeMode.value) {
    onCellClickRangeMode(empId, date, event);
    return;
  }
  if (event.shiftKey && lastAnchor.value) {
    const [aEmp, aDate] = lastAnchor.value.split('|') as [string, string];
    selected.value = rectKeys(Number(aEmp), aDate, empId, date);
    msg.value = t('attendance.scheduling.selectedHint', { count: selected.value.size });
    openBatchPopup(empId, date, event);
    return;
  }
  const key = cellKey(empId, date);
  if (selected.value.has(key) && selected.value.size > 0) {
    togglePending.value = key;
    dragging.value = true;
    dragMoved.value = false;
    dragAnchor.value = key;
    lastAnchor.value = key;
    return;
  }
  togglePending.value = null;
  dragging.value = true;
  dragMoved.value = false;
  dragAnchor.value = key;
  lastAnchor.value = key;
  selected.value = new Set([key]);
}

function onCellMouseEnter(empId: number, date: string): void {
  if (!dragging.value || rangeMode.value || !dragAnchor.value) return;
  const [aEmp, aDate] = dragAnchor.value.split('|') as [string, string];
  const sel = rectKeys(Number(aEmp), aDate, empId, date);
  if (sel.size > 1) {
    dragMoved.value = true;
    togglePending.value = null;
  }
  selected.value = sel;
}

function onCellMouseUp(empId: number, date: string, event: MouseEvent): void {
  if (!dragging.value) return;
  dragging.value = false;
  if (togglePending.value && !dragMoved.value) {
    const key = togglePending.value;
    togglePending.value = null;
    const next = new Set(selected.value);
    next.delete(key);
    selected.value = next;
    lastAnchor.value = key;
    msg.value = next.size
      ? t('attendance.scheduling.toggleOff', { count: next.size })
      : t('attendance.scheduling.selectionCleared');
    return;
  }
  togglePending.value = null;
  if (!dragMoved.value) {
    selected.value = new Set([cellKey(empId, date)]);
  } else {
    msg.value = t('attendance.scheduling.selectedHint', { count: selected.value.size });
  }
  openBatchPopup(empId, date, event);
}

function activateDate(empId: number, date: string, event: MouseEvent): void {
  if (event.detail !== 0 || !canEdit.value) return;
  if (rangeMode.value) {
    onCellClickRangeMode(empId, date, event);
    return;
  }
  const key = cellKey(empId, date);
  lastAnchor.value = key;
  selected.value = new Set([key]);
  openBatchPopup(empId, date, event);
}

function navigateDate(empId: number, date: string, event: KeyboardEvent): void {
  const directions: Record<string, [number, number]> = {
    ArrowLeft: [0, -1],
    ArrowRight: [0, 1],
    ArrowUp: [-1, 0],
    ArrowDown: [1, 0],
  };
  const direction = directions[event.key];
  if (!direction) return;
  event.preventDefault();
  const row = employees.value.findIndex((emp) => emp.id === empId) + direction[0];
  const col = days.value.indexOf(date) + direction[1];
  if (row < 0 || col < 0 || !gridViewport.value) return;
  const target = gridViewport.value.querySelector<HTMLElement>(
    `tbody tr:nth-child(${row + 1}) td:nth-child(${col + 2}) .date-button`,
  );
  target?.focus();
}

function endDrag(): void {
  dragging.value = false;
  togglePending.value = null;
}
function onKeyDown(event: KeyboardEvent): void {
  if (event.key === 'Escape') {
    if (cancelRowDrag()) return;
    if (selected.value.size) clearSelection();
    closePopup();
  }
}
function onDocumentClick(event: MouseEvent): void {
  if (popup.value.visible || !selected.value.size) return;
  if ((event.target as HTMLElement).closest('.grid-wrap, .batch-bar, .cell-popup')) return;
  clearSelection();
}

function readonlyMessage(): string {
  return isStaff.value
    ? t('attendance.scheduling.readonlyStaff')
    : t('attendance.scheduling.readonlyHr');
}
function toggleRow(empId: number, event: MouseEvent): void {
  if (!canWrite.value) {
    msg.value = readonlyMessage();
    return;
  }
  const keys = days.value.map((date) => cellKey(empId, date));
  const all = keys.every((key) => selected.value.has(key));
  const next = new Set(selected.value);
  keys.forEach((key) => (all ? next.delete(key) : next.add(key)));
  selected.value = next;
  if (all) {
    msg.value = t('attendance.scheduling.rowDeselected');
  } else {
    msg.value = t('attendance.scheduling.rowSelected', { count: keys.length });
    openBatchPopup(empId, days.value[0] ?? '', event);
  }
}
function toggleColumn(date: string, event: MouseEvent): void {
  if (!canWrite.value) {
    msg.value = readonlyMessage();
    return;
  }
  const keys = employees.value.map((emp) => cellKey(emp.id, date));
  const all = keys.every((key) => selected.value.has(key));
  const next = new Set(selected.value);
  keys.forEach((key) => (all ? next.delete(key) : next.add(key)));
  selected.value = next;
  if (all) {
    msg.value = t('attendance.scheduling.colDeselected');
  } else {
    msg.value = t('attendance.scheduling.colSelected', { date, count: keys.length });
    openBatchPopup(employees.value[0]?.id ?? null, date, event);
  }
}

const bulkShift = computed<number | '' | null>({
  get: () =>
    bulkMode.value === 'employee'
      ? rowShiftId.value
      : bulkMode.value === 'date'
        ? colShiftId.value
        : batchShiftId.value,
  set: (value) => {
    if (bulkMode.value === 'employee') rowShiftId.value = value;
    else if (bulkMode.value === 'date') colShiftId.value = value;
    else batchShiftId.value = value;
  },
});
const bulkShiftOptions = computed(() =>
  bulkMode.value === 'employee'
    ? rowShifts.value
    : bulkMode.value === 'date'
      ? colShifts.value
      : batchShifts.value,
);
const copyWeeks = computed(() => days.value.filter((date) => weekPairs(days.value, date).length));

interface BulkPlan {
  hint?: string;
  label?: string;
  shiftId?: number | null;
  employeeCount?: number;
  cellCount?: number;
  from?: string;
  to?: string;
  changes?: BulkCell[];
}
const bulkPlan = computed<BulkPlan>(() => {
  const mode = bulkMode.value;
  if (!employees.value.length) return { hint: t('attendance.scheduling.planNoEmployees') };
  if (mode === 'week') {
    const pairs = weekPairs(days.value, copyWeekStart.value);
    if (!pairs.length) return { hint: t('attendance.scheduling.planNoWeek') };
    const cells: BulkCell[] = employees.value.flatMap((emp) =>
      pairs.map((pair) => ({
        employeeId: emp.id,
        date: pair.to,
        shiftId: getShift(emp.id, pair.from),
      })),
    );
    return {
      ...previewBatch(cells, getShift),
      label: t('attendance.scheduling.planCopyWeek', {
        from: pairs[0]?.from ?? '',
        to: pairs[pairs.length - 1]?.from ?? '',
      }),
      shiftId: null,
    };
  }
  let targets: Array<{ employeeId: number; date: string }>;
  if (mode === 'employee') {
    const from = days.value.indexOf(rowStart.value);
    const to = days.value.indexOf(rowEnd.value);
    if (!rowEmpId.value || from < 0 || from > to) {
      return { hint: t('attendance.scheduling.planSelectEmployeeRange') };
    }
    const empId = rowEmpId.value;
    targets = days.value
      .slice(from, to + 1)
      .filter((date) => !rowSkipRest.value || !isRestDay(date))
      .map((date) => ({ employeeId: empId, date }));
  } else if (mode === 'date') {
    if (!days.value.includes(colDate.value)) {
      return { hint: t('attendance.scheduling.planSelectDate') };
    }
    targets = employees.value.map((emp) => ({ employeeId: emp.id, date: colDate.value }));
  } else {
    if (!selected.value.size) return { hint: t('attendance.scheduling.planSelectCells') };
    targets = [...selected.value].map((key) => {
      const [id, date] = key.split('|') as [string, string];
      return { employeeId: Number(id), date };
    });
  }
  if (!targets.length) return { hint: t('attendance.scheduling.planNoDates') };
  const choice = bulkShift.value;
  if (choice === null) return { hint: t('attendance.scheduling.planSelectShift') };
  if (choice !== '' && !bulkShiftOptions.value.some((shift) => shift.id === choice)) {
    return { hint: t('attendance.scheduling.planShiftNotApplicable') };
  }
  const shiftId = choice === '' ? null : choice;
  const cells: BulkCell[] = targets.map((target) => ({ ...target, shiftId }));
  return {
    ...previewBatch(cells, getShift),
    label: t('attendance.scheduling.planLabel', {
      mode: bulkTool.value?.label ?? '',
      shift: shiftLabelOf(shiftId),
    }),
    shiftId,
  };
});

function applyBulkPlan(): void {
  const plan = bulkPlan.value;
  if (!canEdit.value || !plan.changes?.length) return;
  for (const cell of plan.changes) {
    const row = grid.value[cell.employeeId];
    if (!row) continue;
    if (cell.shiftId === null) delete row[cell.date];
    else row[cell.date] = cell.shiftId;
  }
  msg.value = t('attendance.scheduling.bulkApplied', { count: plan.changes.length });
}
function openSelectionTools(): void {
  bulkMode.value = 'selection';
  if (bulkTools.value) {
    bulkTools.value.open = true;
    bulkTools.value.querySelector('summary')?.focus();
  }
}
function selectAllWorkdays(): void {
  const sel = new Set<string>();
  for (const emp of employees.value) {
    for (const date of days.value) {
      if (!isRestDay(date)) sel.add(cellKey(emp.id, date));
    }
  }
  selected.value = sel;
  msg.value = t('attendance.scheduling.workdaysSelected', { count: sel.size });
}
function clearSelection(): void {
  selected.value = new Set();
  rangeStart.value = null;
  msg.value = t('attendance.scheduling.selectionEmptied');
}
function closePopup(): void {
  popup.value.visible = false;
  popupTrigger?.focus({ preventScroll: true });
  popupTrigger = null;
}
function applyPopup(shiftId: number | null): void {
  if (popup.value.empId === null) return;
  const key = cellKey(popup.value.empId, popup.value.date);
  const targets = selected.value.has(key) && selected.value.size > 1 ? [...selected.value] : [key];
  for (const target of targets) {
    const [empId, date] = target.split('|') as [string, string];
    const row = grid.value[Number(empId)];
    if (!row) continue;
    if (shiftId) row[date] = shiftId;
    else delete row[date];
  }
  msg.value = shiftId
    ? t('attendance.scheduling.appliedShift', {
        name: shiftsById.value.get(shiftId)?.name ?? '',
        count: targets.length,
      })
    : t('attendance.scheduling.appliedRest', { count: targets.length });
  closePopup();
}
async function clearMonth(): Promise<void> {
  if (!canWrite.value) {
    msg.value = readonlyMessage();
    return;
  }
  try {
    await ElMessageBox.confirm(
      t('attendance.scheduling.clearMonthConfirm'),
      t('common.confirm'),
      {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  for (const emp of employees.value) grid.value[emp.id] = {};
  msg.value = t('attendance.scheduling.monthCleared');
}
async function save(): Promise<void> {
  if (!canEdit.value || !dirty.value) return;
  cancelRowDrag();
  busy.value = 'schedule';
  try {
    const [year, month] = monthStr.value.split('-').map(Number) as [number, number];
    const cells: Array<{ employeeId: number; date: string; shiftId: number }> = [];
    for (const emp of employees.value) {
      for (const [date, shiftId] of Object.entries(grid.value[emp.id] ?? {})) {
        cells.push({ employeeId: emp.id, date, shiftId });
      }
    }
    const result = await attendanceApi.saveMonthGrid({
      groupId: groupId.value,
      year,
      month,
      cells,
    });
    markClean();
    msg.value = t('attendance.scheduling.saved', {
      employees: result.employees,
      schedules: result.schedules,
      changes: result.changeCount,
    });
  } catch (error) {
    msg.value = t('attendance.saveFailed', {
      message: error instanceof Error ? error.message : String(error),
    });
  } finally {
    busy.value = '';
  }
}

const statusText = computed(() => {
  if (dragEmpId.value !== null) {
    if (dropTarget.value?.allowed === false) return t('attendance.scheduling.crossDeptOrder');
    return t('attendance.scheduling.draggingRow', {
      name: employeeById.value.get(dragEmpId.value)?.name ?? '',
    });
  }
  return busy.value === 'load' ? t('attendance.scheduling.loading') : msg.value;
});

onMounted(() => {
  window.addEventListener('mouseup', endDrag);
  window.addEventListener('keydown', onKeyDown);
  document.addEventListener('click', onDocumentClick);
  void reload({ refreshGroups: true });
});
onUnmounted(() => {
  window.removeEventListener('mouseup', endDrag);
  window.removeEventListener('keydown', onKeyDown);
  document.removeEventListener('click', onDocumentClick);
});
</script>

<template>
  <div class="p-2">
  <div class="schedule-page">
    <section class="bf-page-header">
      <div>
        <div class="flex items-center gap-2.5">
          <CalendarDays class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.scheduling.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.scheduling.subtitle') }}
        </p>
      </div>
    </section>

    <section class="bf-card px-4 py-3 flex flex-wrap items-center gap-3">
      <label class="flex items-center gap-2 text-sm">
        {{ t('attendance.scheduling.group') }}
        <el-select v-model="groupKey" :disabled="Boolean(busy)" class="!w-56" @change="reload()">
          <el-option
            v-if="canSeeAll || isStaff || !groups.length"
            value="all"
            :label="t('attendance.scheduling.allEmployees')"
          />
          <el-option
            v-for="group in groups"
            :key="group.groupId as number"
            :value="String(group.groupId)"
            :label="
              t('attendance.scheduling.groupOption', {
                name: group.name,
                count: group.employeeCount,
              })
            "
          />
        </el-select>
      </label>
      <label class="flex items-center gap-2 text-sm">
        {{ t('attendance.scheduling.month') }}
        <el-date-picker
          v-model="monthStr"
          type="month"
          value-format="YYYY-MM"
          :disabled="Boolean(busy)"
          :clearable="false"
          class="!w-40"
          @change="reload()"
        />
      </label>
      <el-button :disabled="Boolean(busy)" @click="reload({ refreshGroups: true })">
        <RefreshCw class="w-4 h-4 mr-1.5" />
        {{ t('attendance.scheduling.reload') }}
      </el-button>
      <RouterLink
        to="/attendance/shifts"
        class="ml-auto text-sm"
        style="color: var(--bf-accent);"
      >
        {{ t('attendance.scheduling.toShifts') }} →
      </RouterLink>
    </section>

    <details v-if="canWrite" ref="bulkTools" class="bf-card schedule-tools batch-bar">
      <summary>
        {{ t('attendance.scheduling.bulkTools') }}
        <span>{{ t('attendance.scheduling.bulkToolsHint') }}</span>
      </summary>
      <div class="bulk-content">
        <div class="bulk-modes" role="group" :aria-label="t('attendance.scheduling.bulkTools')">
          <button
            v-for="mode in bulkModes"
            :key="mode.id"
            type="button"
            :aria-pressed="bulkMode === mode.id"
            :disabled="Boolean(busy)"
            @click="bulkMode = mode.id"
          >
            {{ mode.label }}
            <span v-if="mode.id === 'selection' && selected.size" class="selection-count">
              {{ selected.size }}
            </span>
          </button>
        </div>
        <p class="bulk-hint">{{ bulkTool?.hint }}</p>
        <fieldset :disabled="Boolean(busy)" class="bulk-fields" :aria-label="bulkTool?.label">
          <template v-if="bulkMode === 'employee'">
            <label>
              {{ t('attendance.scheduling.employee') }}
              <el-select
                v-model="rowEmpId"
                :placeholder="t('attendance.scheduling.selectEmployee')"
                class="!w-52"
                @change="rowShiftId = null"
              >
                <el-option
                  v-for="emp in employees"
                  :key="emp.id"
                  :value="emp.id"
                  :label="`${emp.name}（${emp.deptName || t('attendance.noDept')}）`"
                />
              </el-select>
            </label>
            <label>
              {{ t('attendance.scheduling.startDate') }}
              <el-date-picker
                v-model="rowStart"
                type="date"
                value-format="YYYY-MM-DD"
                :disabled-date="(d: Date) => !days.includes(fmtLocal(d))"
                class="!w-44"
              />
            </label>
            <label>
              {{ t('attendance.scheduling.endDate') }}
              <el-date-picker
                v-model="rowEnd"
                type="date"
                value-format="YYYY-MM-DD"
                :disabled-date="(d: Date) => !days.includes(fmtLocal(d))"
                class="!w-44"
              />
            </label>
          </template>
          <label v-else-if="bulkMode === 'date'">
            {{ t('attendance.scheduling.date') }}
            <el-date-picker
              v-model="colDate"
              type="date"
              value-format="YYYY-MM-DD"
              :disabled-date="(d: Date) => !days.includes(fmtLocal(d))"
              class="!w-44"
            />
          </label>
          <label v-else-if="bulkMode === 'week'">
            {{ t('attendance.scheduling.targetMonday') }}
            <el-select v-model="copyWeekStart" class="!w-44">
              <el-option
                v-if="!copyWeeks.length"
                value=""
                disabled
                :label="t('attendance.scheduling.noCopyWeek')"
              />
              <el-option v-for="week in copyWeeks" :key="week" :value="week" :label="week" />
            </el-select>
          </label>
          <label v-if="bulkMode !== 'week'">
            {{ t('attendance.scheduling.shift') }}
            <el-select
              v-model="bulkShift"
              :placeholder="t('attendance.scheduling.selectShift')"
              class="!w-60"
            >
              <el-option
                v-for="shift in bulkShiftOptions"
                :key="shift.id"
                :value="shift.id"
                :label="`${shift.name}（${(shift.startTime ?? '').slice(0, 5)}–${(shift.endTime ?? '').slice(0, 5)}）`"
              />
              <el-option value="" :label="t('attendance.scheduling.restClear')" />
            </el-select>
          </label>
          <label v-if="bulkMode === 'employee'" class="bulk-check">
            <el-checkbox v-model="rowSkipRest">
              {{ t('attendance.scheduling.skipRestDay') }}
            </el-checkbox>
          </label>
          <div v-if="bulkMode === 'selection'" class="bulk-selection">
            <el-button :disabled="!employees.length" @click="selectAllWorkdays">
              {{ t('attendance.scheduling.selectWorkdays') }}
            </el-button>
            <el-button :disabled="!selected.size" @click="clearSelection">
              {{ t('attendance.scheduling.clearSelection') }}
            </el-button>
          </div>
        </fieldset>
        <div class="bulk-preview">
          <div aria-live="polite">
            <strong>{{ t('attendance.scheduling.previewTitle') }}</strong>
            <p v-if="bulkPlan.hint">{{ bulkPlan.hint }}</p>
            <template v-else>
              <p>
                {{
                  t('attendance.scheduling.previewSummary', {
                    employees: bulkPlan.employeeCount ?? 0,
                    cells: bulkPlan.cellCount ?? 0,
                    changes: bulkPlan.changes?.length ?? 0,
                  })
                }}
              </p>
              <p>
                {{ bulkPlan.from }}
                <template v-if="bulkPlan.from !== bulkPlan.to">– {{ bulkPlan.to }}</template>
                · {{ bulkPlan.label }}
              </p>
            </template>
          </div>
          <el-button
            type="primary"
            :disabled="Boolean(busy) || !bulkPlan.changes?.length"
            @click="applyBulkPlan"
          >
            {{ t('attendance.scheduling.applyToGrid') }}
          </el-button>
        </div>
        <div class="bulk-danger">
          <el-button
            link
            type="danger"
            size="small"
            :disabled="Boolean(busy) || !employees.length"
            @click="clearMonth"
          >
            {{ t('attendance.scheduling.clearMonth') }}
          </el-button>
        </div>
      </div>
    </details>

    <section class="bf-card schedule-board" aria-labelledby="schedule-grid-title">
      <header class="board-header">
        <div>
          <h3 id="schedule-grid-title">{{ t('attendance.scheduling.gridTitle') }}</h3>
          <p>
            {{
              t('attendance.scheduling.gridSummary', {
                employees: employees.length,
                days: days.length,
              })
            }}
            <span v-if="isHr && !isSuperAdmin">· {{ t('attendance.scheduling.hrReadonly') }}</span>
            <span v-else-if="isStaff">· {{ t('attendance.scheduling.mySchedule') }}</span>
          </p>
        </div>
        <div class="schedule-actions">
          <el-checkbox
            v-if="canWrite"
            v-model="rangeMode"
            :disabled="Boolean(busy)"
            :title="t('attendance.scheduling.rangeModeTitle')"
            @change="rangeStart = null"
          >
            {{ t('attendance.scheduling.rangeMode') }}
          </el-checkbox>
          <el-button :disabled="!days.length || Boolean(busy)" @click="jumpToDate">
            <CalendarDays class="w-4 h-4 mr-1.5" />
            {{
              days.includes(todayStr)
                ? t('attendance.scheduling.jumpToday')
                : t('attendance.scheduling.jumpMonthStart')
            }}
          </el-button>
        </div>
      </header>

      <div v-if="canWrite" class="save-bar" role="group" :aria-label="t('attendance.scheduling.saveGrid')">
        <div class="save-state">
          <span v-if="dirty" class="pending-pill">{{ t('attendance.scheduling.dirtySchedule') }}</span>
          <span v-if="orderDirty" class="pending-pill">{{ t('attendance.scheduling.dirtyOrder') }}</span>
          <span v-if="!dirty && !orderDirty">{{ t('attendance.scheduling.noDirty') }}</span>
        </div>
        <div class="schedule-actions">
          <el-button v-if="orderDirty" :disabled="Boolean(busy)" @click="undoOrder">
            {{ t('attendance.scheduling.undoOrder') }}
          </el-button>
          <el-button :disabled="!orderDirty || Boolean(busy)" @click="saveOrder">
            {{
              busy === 'order'
                ? t('attendance.scheduling.savingOrder')
                : t('attendance.scheduling.saveOrder')
            }}
          </el-button>
          <el-button type="primary" :disabled="!dirty || Boolean(busy)" @click="save">
            {{
              busy === 'schedule'
                ? t('attendance.scheduling.savingGrid')
                : t('attendance.scheduling.saveGrid')
            }}
          </el-button>
        </div>
      </div>

      <p v-if="canWrite" class="board-help">{{ t('attendance.scheduling.boardHelp') }}</p>
      <p class="schedule-status" role="status">{{ statusText }}</p>

      <div
        ref="gridViewport"
        class="grid-wrap"
        :class="{ 'row-dragging': dragEmpId !== null }"
        tabindex="0"
        role="region"
        :aria-label="t('attendance.scheduling.gridTitle')"
        :aria-busy="busy === 'load'"
      >
        <table v-if="employees.length" class="grid" aria-labelledby="schedule-grid-title">
          <thead>
            <tr>
              <th scope="col" class="emp-col">{{ t('attendance.scheduling.employeeDept') }}</th>
              <th
                v-for="day in dayColumns"
                :key="day.date"
                scope="col"
                class="col-head"
                :class="{ weekend: day.weekend, today: day.today }"
                :aria-current="day.today ? 'date' : undefined"
                :title="day.date"
              >
                <button
                  v-if="canWrite"
                  type="button"
                  class="heading-button"
                  :disabled="Boolean(busy)"
                  @click="toggleColumn(day.date, $event)"
                >
                  {{ day.date.slice(8) }}
                  <small>{{ day.week }}</small>
                  <small v-if="day.calName" class="cal-name" :class="{ statutory: day.statutory }">
                    {{ day.calName }}
                  </small>
                </button>
                <span v-else class="heading-button">
                  {{ day.date.slice(8) }}
                  <small>{{ day.week }}</small>
                  <small v-if="day.calName" class="cal-name" :class="{ statutory: day.statutory }">
                    {{ day.calName }}
                  </small>
                </span>
              </th>
              <th scope="col" class="total-col">{{ t('attendance.scheduling.totalHours') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="emp in employees"
              :key="emp.id"
              :data-employee-id="emp.id"
              :class="{
                'drag-source': dragEmpId === emp.id,
                'drop-before':
                  dropTarget?.id === emp.id && dropTarget.allowed && dropTarget.edge === 'before',
                'drop-after':
                  dropTarget?.id === emp.id && dropTarget.allowed && dropTarget.edge === 'after',
                'drop-blocked': dropTarget?.id === emp.id && !dropTarget.allowed,
              }"
            >
              <th scope="row" class="emp-col row-head">
                <div class="employee-cell">
                  <button
                    v-if="canWrite"
                    type="button"
                    class="drag-handle icon-button"
                    :disabled="
                      Boolean(busy) ||
                      (orderNeighbors.get(emp.id)?.previous == null &&
                        orderNeighbors.get(emp.id)?.next == null)
                    "
                    :aria-label="t('attendance.scheduling.dragHandle', { name: emp.name })"
                    @pointerdown="startRowDrag(emp.id, $event)"
                    @pointermove="moveRowDrag"
                    @pointerup="finishRowDrag"
                    @pointercancel="cancelRowDrag"
                    @lostpointercapture="cancelRowDrag"
                  >
                    <GripVertical aria-hidden="true" />
                  </button>
                  <button
                    v-if="canWrite"
                    type="button"
                    class="employee-name"
                    :disabled="Boolean(busy)"
                    @click="toggleRow(emp.id, $event)"
                  >
                    {{ emp.name }}
                    <small>{{ emp.deptName || t('attendance.noDept') }}</small>
                  </button>
                  <span v-else class="employee-name">
                    {{ emp.name }}
                    <small>{{ emp.deptName || t('attendance.noDept') }}</small>
                  </span>
                  <div v-if="canWrite" class="order-btns">
                    <button
                      type="button"
                      class="icon-button"
                      :aria-label="t('attendance.scheduling.moveUp', { name: emp.name })"
                      :disabled="Boolean(busy) || orderNeighbors.get(emp.id)?.previous == null"
                      @click="
                        moveEmployee(emp.id, orderNeighbors.get(emp.id)?.previous as number, 'before')
                      "
                    >
                      <ArrowUp aria-hidden="true" />
                    </button>
                    <button
                      type="button"
                      class="icon-button"
                      :aria-label="t('attendance.scheduling.moveDown', { name: emp.name })"
                      :disabled="Boolean(busy) || orderNeighbors.get(emp.id)?.next == null"
                      @click="
                        moveEmployee(emp.id, orderNeighbors.get(emp.id)?.next as number, 'after')
                      "
                    >
                      <ArrowDown aria-hidden="true" />
                    </button>
                  </div>
                </div>
              </th>
              <td
                v-for="day in dayColumns"
                :key="day.date"
                class="date-cell"
                :class="{
                  weekend: day.weekend,
                  today: day.today,
                  selected: selected.has(cellKey(emp.id, day.date)),
                  assigned: Boolean(getShift(emp.id, day.date)),
                }"
                :style="
                  getShift(emp.id, day.date)
                    ? {
                        '--shift-color':
                          shiftsById.get(getShift(emp.id, day.date) as number)?.color || '#0f766e',
                      }
                    : {}
                "
                :title="`${emp.name} · ${day.date} · ${shiftLabelOf(getShift(emp.id, day.date))}`"
                @mousedown.left.prevent="onCellMouseDown(emp.id, day.date, $event)"
                @mouseenter="onCellMouseEnter(emp.id, day.date)"
                @mouseup.left="onCellMouseUp(emp.id, day.date, $event)"
              >
                <button
                  v-if="canWrite"
                  type="button"
                  class="date-button"
                  :tabindex="focusedCell === cellKey(emp.id, day.date) ? 0 : -1"
                  :disabled="Boolean(busy)"
                  :aria-label="`${emp.name} · ${day.date} · ${shiftLabelOf(getShift(emp.id, day.date))}`"
                  @focus="focusedCell = cellKey(emp.id, day.date)"
                  @keydown="navigateDate(emp.id, day.date, $event)"
                  @click="activateDate(emp.id, day.date, $event)"
                >
                  <span v-if="getShift(emp.id, day.date)" class="cell-shift">
                    {{ shiftLabelOf(getShift(emp.id, day.date)) }}
                  </span>
                  <span v-else class="rest-mark" aria-hidden="true">·</span>
                </button>
                <span v-else-if="getShift(emp.id, day.date)" class="cell-shift">
                  {{ shiftLabelOf(getShift(emp.id, day.date)) }}
                </span>
                <span v-else class="rest-mark" aria-hidden="true">·</span>
              </td>
              <td class="total-col">{{ totalHours(emp.id) }} {{ t('attendance.hoursUnit') }}</td>
            </tr>
          </tbody>
        </table>
        <p v-else class="empty-grid">
          {{ busy === 'load' ? t('attendance.scheduling.loading') : t('attendance.scheduling.emptyGrid') }}
        </p>
      </div>

      <div v-if="selected.size && canEdit" class="selection-bar batch-bar">
        <b>{{ t('attendance.scheduling.selectedCells', { count: selected.size }) }}</b>
        <el-button size="small" @click="openSelectionTools">
          {{ t('attendance.scheduling.editSelected') }}
        </el-button>
        <el-button size="small" @click="clearSelection">
          {{ t('attendance.scheduling.clearSelection') }}
        </el-button>
      </div>

      <footer v-if="shifts.length" class="shift-legend">
        <span v-for="shift in shifts" :key="shift.id">
          <i :style="{ backgroundColor: shift.color || '#0f766e' }" aria-hidden="true" />
          {{ shift.name }}
        </span>
        <span>· {{ t('attendance.rest') }}</span>
      </footer>
    </section>
  </div>

  <div v-if="popup.visible" class="popup-overlay" @click="closePopup" />
  <div
    v-if="popup.visible"
    ref="popupElement"
    class="cell-popup"
    role="dialog"
    :aria-label="t('attendance.scheduling.selectShift')"
    :style="{ left: `${popup.x}px`, top: `${popup.y}px` }"
  >
    <p>
      <b>{{ t('attendance.scheduling.popupTitle', { date: popup.date }) }}</b>
      <span v-if="selected.size > 1">
        {{ t('attendance.scheduling.popupApplyTo', { count: selected.size }) }}
      </span>
    </p>
    <button
      v-for="shift in popupShifts"
      :key="shift.id"
      type="button"
      :style="{ borderColor: shift.color || undefined }"
      @click="applyPopup(shift.id)"
    >
      {{ shift.name }} {{ (shift.startTime ?? '').slice(0, 5) }}-{{ (shift.endTime ?? '').slice(0, 5) }}
      <span v-if="shift.overnight">（{{ t('attendance.shifts.overnight') }}）</span>
    </button>
    <button type="button" @click="applyPopup(null)">
      {{ t('attendance.scheduling.popupRest') }}
    </button>
    <button type="button" @click="closePopup">{{ t('common.cancel') }}</button>
  </div>
  </div>
</template>

<style scoped>
.schedule-page {
  --emp-width: 168px;
  display: grid;
  min-width: 0;
  gap: 14px;
}
.schedule-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.schedule-tools summary {
  padding: 12px 16px;
  cursor: pointer;
  font-weight: 650;
  font-size: 14px;
}
.schedule-tools summary span {
  margin-inline-start: 6px;
  color: var(--bf-text-muted);
  font-weight: 400;
  font-size: 12px;
}
.bulk-content {
  padding: 0 16px 12px;
}
.bulk-modes {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  padding: 5px;
  border-radius: 9px;
  background: var(--bf-bg-muted, rgba(127, 127, 127, 0.08));
}
.bulk-modes button {
  padding: 6px 12px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  color: inherit;
  cursor: pointer;
  font-size: 13px;
}
.bulk-modes button[aria-pressed='true'] {
  border-color: var(--bf-border-subtle);
  color: var(--bf-accent);
  background: var(--bf-bg-surface);
  font-weight: 650;
}
.selection-count {
  margin-inline-start: 4px;
  color: var(--bf-accent);
  font-size: 11px;
}
.bulk-hint {
  margin: 10px 0;
  color: var(--bf-text-secondary);
  font-size: 13px;
}
.bulk-fields {
  display: flex;
  align-items: end;
  flex-wrap: wrap;
  gap: 8px 14px;
  border: 0;
  margin: 0;
  padding: 0 0 12px;
  min-width: 0;
}
.bulk-fields label {
  display: grid;
  gap: 4px;
  font-size: 13px;
}
.bulk-fields .bulk-check {
  display: flex;
  align-items: center;
  padding-block: 7px;
}
.bulk-selection {
  display: flex;
  gap: 8px;
  align-self: end;
}
.bulk-preview,
.save-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}
.bulk-preview {
  border: 1px solid var(--bf-border-subtle);
  border-radius: 9px;
  padding: 10px 12px;
  font-size: 13px;
}
.bulk-preview p {
  margin: 4px 0 0;
  color: var(--bf-text-secondary);
}
.bulk-danger {
  display: flex;
  justify-content: end;
  margin-top: 6px;
}
.pending-pill {
  padding: 4px 8px;
  background: #fff4db;
  border-radius: 999px;
  color: #865412;
  font-size: 12px;
  white-space: nowrap;
}
.save-bar {
  margin: 0 16px 6px;
  padding: 8px 10px;
  border: 1px solid var(--bf-border-subtle);
  border-radius: 9px;
}
.save-state {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  color: var(--bf-text-muted);
  font-size: 12px;
}
.schedule-board {
  overflow: hidden;
  padding: 0;
}
.board-header {
  padding: 14px 16px 8px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.board-header h3 {
  margin: 0;
  font-size: 17px;
}
.board-header p {
  margin: 4px 0 0;
  color: var(--bf-text-secondary);
  font-size: 13px;
}
.board-help,
.schedule-status {
  margin: 0;
  padding: 4px 16px;
  color: var(--bf-text-muted);
  font-size: 12px;
  line-height: 1.6;
}
.schedule-status {
  color: var(--bf-accent);
  min-height: 27px;
}
.selection-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  border-top: 1px solid var(--bf-border-subtle);
  padding: 8px 14px;
  font-size: 13px;
}
.grid-wrap {
  max-height: min(65dvh, 660px);
  overflow: auto;
  border-block: 1px solid var(--bf-border-subtle);
  scroll-padding: 48px 0 0 var(--emp-width);
}
.grid {
  width: 100%;
  min-width: max-content;
  border-collapse: separate;
  border-spacing: 0;
}
.grid th,
.grid td {
  border-bottom: 1px solid var(--bf-border-subtle);
  border-right: 1px solid var(--bf-border-subtle);
  text-align: center;
  font-size: 12px;
  height: 44px;
  min-width: 52px;
  background: var(--bf-bg-surface);
  color: var(--bf-text-primary);
}
.grid thead th {
  position: sticky;
  top: 0;
  z-index: 2;
}
.grid .today {
  background-color: color-mix(in srgb, var(--bf-accent) 12%, var(--bf-bg-surface));
}
.grid thead th.today {
  color: var(--bf-accent);
  border-bottom: 2px solid var(--bf-accent);
}
.grid .emp-col {
  position: sticky;
  left: 0;
  min-width: var(--emp-width);
  max-width: var(--emp-width);
  z-index: 1;
  text-align: left;
  padding: 0 6px;
}
.grid thead .emp-col {
  z-index: 3;
  padding-inline-start: 12px;
}
.grid .total-col {
  min-width: 84px;
  padding: 4px 6px;
  font-weight: 650;
}
.grid td.weekend,
.grid th.weekend:not(.today) {
  background-color: color-mix(in srgb, var(--bf-text-muted) 8%, var(--bf-bg-surface));
}
.cal-name {
  display: block;
  color: #b45309;
  font-size: 10px;
  line-height: 1.2;
}
.cal-name.statutory {
  color: #dc2626;
  font-weight: 700;
}
.grid td.assigned {
  background-color: color-mix(in srgb, var(--shift-color) 18%, var(--bf-bg-surface));
}
.grid td.selected {
  outline: 2px solid var(--bf-accent);
  outline-offset: -2px;
  background-color: color-mix(in srgb, var(--bf-accent) 22%, var(--bf-bg-surface));
}
.employee-cell {
  display: flex;
  gap: 3px;
  align-items: center;
}
.employee-name,
.heading-button,
.date-button {
  display: block;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  font-weight: 650;
  padding: 4px;
  cursor: pointer;
}
.employee-name {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
  text-align: left;
}
span.employee-name,
span.heading-button {
  cursor: default;
}
.employee-name small,
.heading-button small {
  display: block;
  color: var(--bf-text-muted);
  font-weight: 400;
  font-size: 10px;
}
.heading-button {
  width: 100%;
}
.date-cell {
  padding: 0;
}
.date-button {
  min-width: 100%;
  min-height: 42px;
  padding-inline: 6px;
  user-select: none;
}
.date-cell:hover:not(.selected),
button.heading-button:hover,
button.employee-name:hover {
  background-color: color-mix(in srgb, var(--bf-accent) 10%, var(--bf-bg-surface));
}
.date-button:focus-visible,
.heading-button:focus-visible,
.employee-name:focus-visible,
.icon-button:focus-visible {
  outline: 2px solid var(--bf-accent);
  outline-offset: -2px;
}
.icon-button {
  display: grid;
  place-items: center;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--bf-accent);
  border-radius: 5px;
  cursor: pointer;
}
.icon-button svg {
  width: 15px;
  height: 15px;
}
.order-btns {
  display: grid;
  flex: none;
}
.order-btns button {
  width: 21px;
  height: 19px;
}
.order-btns button:disabled {
  opacity: 0.27;
}
.drag-handle {
  flex: none;
  width: 26px;
  height: 32px;
  cursor: grab;
  touch-action: none;
  user-select: none;
}
.row-dragging,
.row-dragging .drag-handle {
  cursor: grabbing;
  user-select: none;
}
.grid .drag-source > * {
  opacity: 0.48;
}
.grid .drop-before > * {
  box-shadow: inset 0 3px 0 var(--bf-accent);
}
.grid .drop-after > * {
  box-shadow: inset 0 -3px 0 var(--bf-accent);
}
.grid .drop-blocked .emp-col {
  background: #feecee;
}
.cell-shift {
  font-weight: 700;
  white-space: nowrap;
}
.rest-mark {
  color: var(--bf-text-muted);
}
.empty-grid {
  margin: 0;
  padding: 32px 14px;
  text-align: center;
  color: var(--bf-text-muted);
}
.shift-legend {
  padding: 10px 16px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  color: var(--bf-text-secondary);
  font-size: 12px;
}
.shift-legend span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.shift-legend i {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}
.popup-overlay {
  position: fixed;
  inset: 0;
  z-index: 2000;
}
.cell-popup {
  position: fixed;
  z-index: 2001;
  background: var(--bf-bg-surface);
  color: var(--bf-text-primary);
  border: 1px solid var(--bf-border-subtle);
  border-radius: 12px;
  padding: 12px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.18);
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: min(248px, calc(100vw - 16px));
  max-height: min(300px, calc(100dvh - 16px));
  overflow: auto;
}
.cell-popup p {
  margin: 0 0 4px;
  font-size: 13px;
}
.cell-popup button {
  padding: 7px 10px;
  border: 1px solid var(--bf-border-subtle);
  border-radius: 8px;
  background: transparent;
  color: inherit;
  cursor: pointer;
  font-size: 13px;
  text-align: left;
}
.cell-popup button:hover {
  background: color-mix(in srgb, var(--bf-accent) 10%, var(--bf-bg-surface));
}
@media (max-width: 600px) {
  .schedule-page {
    --emp-width: 132px;
  }
  .grid th,
  .grid td {
    min-width: 46px;
  }
}
</style>
