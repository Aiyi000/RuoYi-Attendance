<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { CalendarRange } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type {
  AttDepartmentOption,
  AttGroupOption,
  MonthlyCell,
  MonthlyDeptRow,
  MonthlyDetail,
  WorkCalendarDay,
} from '@/api/attendance/types';

defineOptions({ name: 'MonthlyReportView' });

const { t } = useI18n();

const now = new Date();
const year = ref(now.getFullYear());
const month = ref(now.getMonth() + 1);
/** 考勤组选择：'all'=全部员工（groupId 传 null），-1=未分组，其余为 groupId。 */
const groupSelection = ref<'all' | number>('all');
const departmentId = ref<number | undefined>(undefined);
const onlyAbnormal = ref(false);

const groupOptions = ref<AttGroupOption[]>([]);
const departments = ref<AttDepartmentOption[]>([]);
const deptRows = ref<MonthlyDeptRow[]>([]);
const detail = ref<MonthlyDetail | null>(null);
const calendar = ref<Record<string, WorkCalendarDay>>({});
const loading = ref(false);

interface DeptTreeNode {
  id: number;
  deptName: string;
  children: DeptTreeNode[];
}

/** 后端部门选项是扁平表（id/parentId），前端拼树供 el-tree-select 用（同 EmployeesView）。 */
const departmentTree = computed<DeptTreeNode[]>(() => {
  const nodes = new Map<number, DeptTreeNode>();
  for (const dept of departments.value) {
    nodes.set(dept.id, { id: dept.id, deptName: dept.deptName, children: [] });
  }
  const roots: DeptTreeNode[] = [];
  for (const dept of departments.value) {
    const node = nodes.get(dept.id) as DeptTreeNode;
    const parent = dept.parentId ? nodes.get(dept.parentId) : undefined;
    if (parent) parent.children.push(node);
    else roots.push(node);
  }
  return roots;
});

const weekNames = computed(() => t('attendance.calendar.weekNames').split(','));
function weekday(date: string): string {
  return weekNames.value[new Date(`${date}T00:00:00`).getDay()] ?? '';
}

function isWeekendDay(date: string): boolean {
  const w = new Date(`${date}T00:00:00`).getDay();
  return w === 0 || w === 6;
}

/** 休息日判定与后端一致：放假日/公司假休、调休上班日不休、其余看周末（照原前端）。 */
function isRestDay(date: string): boolean {
  const ex = calendar.value[date];
  if (ex) return ex.dayType !== 'ADJUSTED_WORKDAY';
  return isWeekendDay(date);
}

/** 节假日历标注：调休上班日标「班」，放假/公司假标假期名，法定日本日标红。 */
function calendarMark(date: string): { text: string; statutory: boolean; adjusted: boolean } | null {
  const ex = calendar.value[date];
  if (!ex) return null;
  if (ex.dayType === 'ADJUSTED_WORKDAY') {
    return { text: t('attendance.calendar.adjustedMark'), statutory: false, adjusted: true };
  }
  return { text: ex.name, statutory: ex.statutory, adjusted: false };
}

function calendarName(date: string): string {
  const ex = calendar.value[date];
  if (!ex) return '';
  return ex.dayType === 'ADJUSTED_WORKDAY' ? t('attendance.calendar.typeAdjusted') : ex.name;
}

function isRestCell(cell: MonthlyCell): boolean {
  return cell.status === 'REST' || !cell.shiftName || cell.shiftName === '休';
}

function shiftLabel(cell: MonthlyCell): string {
  return isRestCell(cell) ? t('attendance.rest') : (cell.shiftName as string);
}

/** 汇总展开后的紧凑日格底色类名（照原前端：mismatch 红、请假蓝、休息灰、未到打卡日淡灰）。 */
function dayCellClass(cell: MonthlyCell): string {
  if (cell.mismatch) return 'day-bad';
  if (cell.status === 'NORMAL' && cell.reason?.startsWith('请假')) return 'day-leave';
  if (cell.status === 'PENDING') return 'day-pending';
  if (isRestDay(cell.date)) return 'day-weekend';
  return '';
}

function shortTime(value: string | null): string {
  return value ? value.slice(0, 5) : '--:--';
}

function formatHours(value: number | null | undefined): string {
  if (value === null || value === undefined) return '-';
  return String(Math.round(value * 100) / 100);
}

/** 紧凑日格悬停提示：日期/假期、班次、打卡、工时、逐段与原因（照原前端）。 */
function dayTitle(cell: MonthlyCell): string {
  const cal = calendarName(cell.date);
  const statutory = calendar.value[cell.date]?.statutory
    ? ` · ${t('attendance.calendar.statutory')}`
    : '';
  const parts = [
    `${cell.date} ${weekday(cell.date)}${cal ? `（${cal}${statutory}）` : ''}`,
    t('attendance.monthlyReport.tooltipShift', { shift: shiftLabel(cell) }),
  ];
  if (!isRestCell(cell)) {
    parts.push(
      t('attendance.monthlyReport.tooltipPunch', {
        in: shortTime(cell.checkIn),
        out: shortTime(cell.checkOut),
      }),
    );
    parts.push(
      t('attendance.monthlyReport.tooltipHours', {
        actual: formatHours(cell.actualHours),
        scheduled: formatHours(cell.scheduledHours),
      }),
    );
    if (cell.segments.length > 1) {
      for (const seg of cell.segments) {
        const reason = seg.normal || !seg.reason ? '' : `（${seg.reason}）`;
        parts.push(
          `${seg.label} ${shortTime(seg.actualIn)}–${shortTime(seg.actualOut)}${reason}`,
        );
      }
    }
  }
  if (cell.status === 'PENDING') parts.push(t('attendance.monthlyReport.pending'));
  if (cell.reason) parts.push(cell.reason);
  return parts.join('\n');
}

async function load(): Promise<void> {
  loading.value = true;
  try {
    const groupId = groupSelection.value === 'all' ? null : groupSelection.value;
    const [detailRes, deptRes, calRes] = await Promise.allSettled([
      attendanceApi.getMonthlyDetail(
        groupId,
        departmentId.value ?? null,
        year.value,
        month.value,
        onlyAbnormal.value,
      ),
      attendanceApi.getMonthlyDeptReport(year.value, month.value),
      attendanceApi.getWorkCalendarMonth(year.value, month.value),
    ]);
    if (detailRes.status === 'fulfilled') detail.value = detailRes.value;
    if (deptRes.status === 'fulfilled') deptRows.value = deptRes.value;
    calendar.value = calRes.status === 'fulfilled' ? calRes.value : {};
  } finally {
    loading.value = false;
  }
}

async function loadOptions(): Promise<void> {
  const [groups, depts] = await Promise.allSettled([
    attendanceApi.listGroupOptions(),
    attendanceApi.listDepartmentOptions(),
  ]);
  if (groups.status === 'fulfilled') groupOptions.value = groups.value;
  if (depts.status === 'fulfilled') departments.value = depts.value;
}

onMounted(async () => {
  await loadOptions();
  await load();
});
</script>

<template>
  <div class="space-y-5">
    <section class="bf-page-header">
      <div>
        <div class="flex items-center gap-2.5">
          <CalendarRange class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">
            {{ t('attendance.monthlyReport.title') }}
          </h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.monthlyReport.subtitle') }}
        </p>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.scheduling.group') }}
        </span>
        <el-select v-model="groupSelection" class="!w-56" @change="load">
          <el-option value="all" :label="t('attendance.scheduling.allEmployees')" />
          <el-option
            v-for="group in groupOptions"
            :key="group.groupId ?? -1"
            :value="group.groupId ?? -1"
            :label="
              t('attendance.scheduling.groupOption', {
                name: group.groupId === null ? t('attendance.ungrouped') : group.name,
                count: group.employeeCount,
              })
            "
          />
        </el-select>
        <el-tree-select
          v-model="departmentId"
          :data="departmentTree"
          :props="({ value: 'id', label: 'deptName', children: 'children' } as any)"
          check-strictly
          clearable
          :placeholder="t('attendance.allDepartments')"
          class="!w-56"
          @change="load"
        />
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.calendar.year') }}
        </span>
        <el-input-number
          v-model="year"
          :controls="false"
          :min="2000"
          :max="2100"
          class="!w-24"
          @change="load"
        />
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.scheduling.month') }}
        </span>
        <el-input-number
          v-model="month"
          :controls="false"
          :min="1"
          :max="12"
          class="!w-20"
          @change="load"
        />
        <el-switch
          v-model="onlyAbnormal"
          :active-text="t('attendance.monthlyReport.onlyAbnormal')"
          @change="load"
        />
        <el-button type="primary" :loading="loading" @click="load">
          {{ t('attendance.monthlyReport.generate') }}
        </el-button>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <h2 class="text-base font-semibold">
        {{ t('attendance.monthlyReport.deptSummaryTitle', { year, month }) }}
      </h2>
      <el-table v-loading="loading" :data="deptRows" class="w-full">
        <el-table-column :label="t('attendance.employees.department')" min-width="140">
          <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
        </el-table-column>
        <el-table-column
          prop="employeeCount"
          :label="t('attendance.monthlyReport.employeeCount')"
          width="80"
          align="center"
        />
        <el-table-column :label="t('attendance.monthlyReport.scheduledHours')" width="100" align="center">
          <template #default="{ row }">{{ formatHours(row.scheduledHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.actualHours')" width="100" align="center">
          <template #default="{ row }">{{ formatHours(row.actualHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.convertedHours')" width="130" align="center">
          <template #default="{ row }">{{ formatHours(row.convertedWorkHours) }}</template>
        </el-table-column>
        <el-table-column
          prop="normalCount"
          :label="t('attendance.monthlyReport.normalCount')"
          width="100"
          align="center"
        />
        <el-table-column :label="t('attendance.monthlyReport.abnormalCount')" width="100" align="center">
          <template #default="{ row }">
            <span :class="row.abnormalCount ? 'count-bad' : ''">{{ row.abnormalCount }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.leaveHours')" width="100" align="center">
          <template #default="{ row }">{{ formatHours(row.leaveHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.remainingAnnual')" width="140" align="center">
          <template #default="{ row }">{{ formatHours(row.remainingAnnualLeaveHours) }}</template>
        </el-table-column>
      </el-table>
      <p v-if="!deptRows.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.monthlyReport.emptyDept') }}
      </p>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-baseline gap-3">
        <h2 class="text-base font-semibold">
          {{ t('attendance.monthlyReport.employeeSummaryTitle', { year, month }) }}
        </h2>
        <span v-if="detail" class="text-sm" style="color: var(--bf-text-muted);">
          {{ t('attendance.monthlyReport.totalPeople', { count: detail.employees.length }) }}
        </span>
      </div>
      <p class="text-sm" style="color: var(--bf-text-secondary);">
        {{ t('attendance.monthlyReport.legend') }}
      </p>

      <el-table
        v-if="detail"
        v-loading="loading"
        :data="detail.employees"
        row-key="employeeId"
        class="w-full"
      >
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="day-grid">
              <div
                v-for="cell in row.cells"
                :key="cell.date"
                class="day-cell"
                :class="dayCellClass(cell)"
                :title="dayTitle(cell)"
              >
                <div class="day-num">
                  <span>{{ cell.date.slice(8) }}</span>
                  <small> {{ weekday(cell.date) }}</small>
                  <span
                    v-if="calendarMark(cell.date)"
                    class="day-mark"
                    :class="{
                      'day-mark-statutory': calendarMark(cell.date)?.statutory,
                      'day-mark-adjusted': calendarMark(cell.date)?.adjusted,
                    }"
                  >
                    {{ calendarMark(cell.date)?.text }}
                  </span>
                </div>
                <div class="day-shift">{{ shiftLabel(cell) }}</div>
                <div v-if="cell.status === 'PENDING'" class="day-hours">
                  {{ t('attendance.monthlyReport.pending') }}
                </div>
                <div v-else-if="!isRestCell(cell)" class="day-hours">
                  {{ formatHours(cell.actualHours) }}h
                </div>
                <div v-else class="day-hours">-</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.employees.name')" width="140" fixed="left">
          <template #default="{ row }">
            <div class="font-medium">{{ row.name }}</div>
            <div class="text-xs" style="color: var(--bf-text-muted);">
              {{ row.deptName || t('attendance.noDept') }}
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.scheduledHours')" width="95" align="center">
          <template #default="{ row }">{{ formatHours(row.totalScheduledHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.actualHours')" width="95" align="center">
          <template #default="{ row }">{{ formatHours(row.totalActualHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.convertedHours')" width="120" align="center">
          <template #default="{ row }">{{ formatHours(row.convertedWorkHours) }}</template>
        </el-table-column>
        <el-table-column prop="normalCount" :label="t('attendance.monthlyReport.normal')" width="70" align="center" />
        <el-table-column :label="t('attendance.monthlyReport.abnormal')" width="70" align="center">
          <template #default="{ row }">
            <span :class="row.abnormalCount ? 'count-bad' : ''">{{ row.abnormalCount }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.late')" width="70" align="center">
          <template #default="{ row }">
            <span :class="row.lateCount ? 'count-bad' : ''">{{ row.lateCount }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.early')" width="70" align="center">
          <template #default="{ row }">
            <span :class="row.earlyCount ? 'count-bad' : ''">{{ row.earlyCount }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.absent')" width="70" align="center">
          <template #default="{ row }">
            <span :class="row.absentCount ? 'count-bad' : ''">{{ row.absentCount }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.leaveHours')" width="95" align="center">
          <template #default="{ row }">{{ formatHours(row.leaveHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.monthlyReport.remainingAnnual')" width="130" align="center">
          <template #default="{ row }">{{ formatHours(row.remainingAnnualLeaveHours) }}</template>
        </el-table-column>
      </el-table>

      <p
        v-if="detail && !detail.employees.length && !loading"
        class="text-sm"
        style="color: var(--bf-text-muted);"
      >
        {{ t('attendance.monthlyReport.emptyDetail') }}
      </p>
    </section>
  </div>
</template>

<style scoped>
.count-bad {
  color: #dc2626;
  font-weight: 700;
}
/* 汇总展开的紧凑日格：一行 7 格（按周排），只显示日期、班次简称与工时，详情放悬停提示 */
.day-grid {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 6px;
  padding: 4px 0;
}
.day-cell {
  border: 1px solid var(--bf-border-subtle);
  border-radius: 6px;
  padding: 4px 6px;
  background: var(--bf-surface);
  min-width: 0;
}
.day-cell.day-bad {
  background: rgba(220, 38, 38, 0.12);
  border-color: rgba(220, 38, 38, 0.45);
  color: #dc2626;
}
.day-cell.day-leave {
  background: rgba(37, 99, 235, 0.1);
}
.day-cell.day-weekend {
  background: var(--bf-bg-subtle);
}
.day-cell.day-pending {
  background: var(--bf-bg-subtle);
  color: var(--bf-text-muted);
}
.day-num {
  font-size: 12px;
  color: var(--bf-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.day-num small {
  color: var(--bf-text-muted);
}
.day-mark {
  margin-left: 4px;
  font-size: 11px;
  color: #b45309;
}
.day-mark-statutory {
  color: #dc2626;
  font-weight: 700;
}
.day-mark-adjusted {
  color: #b45309;
  font-weight: 700;
}
.day-shift {
  font-weight: 700;
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.day-hours {
  font-size: 12px;
  color: var(--bf-text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.day-cell.day-bad .day-hours {
  color: #dc2626;
}
</style>
