<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage } from 'element-plus';
import { ClipboardCheck, Play, Plus, RefreshCw, Trash2 } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type {
  AttDepartmentOption,
  AttEmployee,
  DailyCheckRow,
  PunchRow,
  SegmentResult,
} from '@/api/attendance/types';

defineOptions({ name: 'DailyCheckView' });

const { t } = useI18n();

/** 本地日期 yyyy-MM-dd（不用 toISOString，避免时区把日期推到前一天）。 */
function localDate(offsetDays = 0): string {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

const date = ref(localDate());
const departmentId = ref<number | undefined>(undefined);
const onlyAbnormal = ref(false);
const rows = ref<DailyCheckRow[]>([]);
const punches = ref<PunchRow[]>([]);
const departments = ref<AttDepartmentOption[]>([]);
const employees = ref<AttEmployee[]>([]);
const loading = ref(false);
const running = ref(false);
const syncing = ref(false);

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

/** 含全部下级部门 id（部门筛选按子树过滤，与后端数据范围口径一致）。 */
function deptSubtreeIds(rootId: number): Set<number> {
  const ids = new Set<number>([rootId]);
  let grew = true;
  while (grew) {
    grew = false;
    for (const dept of departments.value) {
      if (dept.parentId && ids.has(dept.parentId) && !ids.has(dept.id)) {
        ids.add(dept.id);
        grew = true;
      }
    }
  }
  return ids;
}

const filteredRows = computed(() => {
  const deptIds = departmentId.value !== undefined ? deptSubtreeIds(departmentId.value) : null;
  return rows.value.filter((row) => {
    if (deptIds && (row.deptId === null || !deptIds.has(row.deptId))) return false;
    if (onlyAbnormal.value && row.status !== 'ABNORMAL') return false;
    return true;
  });
});

const normalCount = computed(() => rows.value.filter((r) => r.status === 'NORMAL').length);
const abnormalCount = computed(() => rows.value.filter((r) => r.status === 'ABNORMAL').length);

/** 打卡录入下拉：优先员工档案；无档案权限时退回核对列表里的人。 */
const punchEmployeeOptions = computed<Array<{ id: number; name: string; deptName: string | null }>>(
  () => {
    if (employees.value.length) {
      return employees.value.map((e) => ({ id: e.id, name: e.name, deptName: e.deptName }));
    }
    const seen = new Map<number, { id: number; name: string; deptName: string | null }>();
    for (const row of rows.value) {
      if (!seen.has(row.employeeId)) {
        seen.set(row.employeeId, {
          id: row.employeeId,
          name: row.employeeName,
          deptName: row.deptName,
        });
      }
    }
    return [...seen.values()];
  },
);

function shortTime(value: string | null): string {
  return value ? value.slice(0, 5) : '--:--';
}

function formatHours(value: number | null): string {
  if (value === null || value === undefined) return '-';
  return String(Math.round(value * 100) / 100);
}

function segmentLine(seg: SegmentResult): string {
  const label = seg.label ? `${seg.label} ` : '';
  const actual = `${shortTime(seg.actualIn)} / ${shortTime(seg.actualOut)}`;
  const expected = t('attendance.dailyCheck.expected', {
    in: shortTime(seg.expectedIn),
    out: shortTime(seg.expectedOut),
  });
  return `${label}${actual}（${expected}）`;
}

function rowClassName({ row }: { row: DailyCheckRow }): string {
  return row.status === 'ABNORMAL' ? 'abnormal-row' : '';
}

async function load(): Promise<void> {
  if (!date.value) return;
  loading.value = true;
  try {
    const [check, punch] = await Promise.allSettled([
      attendanceApi.listDailyCheck(date.value),
      attendanceApi.listPunches(date.value),
    ]);
    if (check.status === 'fulfilled') rows.value = check.value;
    punches.value = punch.status === 'fulfilled' ? punch.value : [];
  } finally {
    loading.value = false;
  }
}

async function loadOptions(): Promise<void> {
  const [depts, emps] = await Promise.allSettled([
    attendanceApi.listDepartmentOptions(),
    attendanceApi.listEmployees(),
  ]);
  if (depts.status === 'fulfilled') departments.value = depts.value;
  if (emps.status === 'fulfilled') employees.value = emps.value;
}

async function handleRun(): Promise<void> {
  if (!date.value) return;
  running.value = true;
  try {
    rows.value = await attendanceApi.runDailyCheck(date.value);
    ElMessage.success(
      t('attendance.dailyCheck.runSuccess', {
        total: rows.value.length,
        normal: normalCount.value,
        abnormal: abnormalCount.value,
      }),
    );
    const punch = await attendanceApi.listPunches(date.value).catch(() => null);
    if (punch) punches.value = punch;
  } finally {
    running.value = false;
  }
}

/** 手动同步钉钉当天打卡（选中部门时按部门名过滤，同原前端），成功后刷新核对列表。 */
async function handleSync(): Promise<void> {
  if (!date.value) return;
  syncing.value = true;
  try {
    const deptName =
      departmentId.value !== undefined
        ? departments.value.find((d) => d.id === departmentId.value)?.deptName
        : undefined;
    const res = await attendanceApi.syncDingTalkAttendance(date.value, date.value, deptName);
    if (res.status === 'FAILED') {
      ElMessage.error(
        t('attendance.dailyCheck.syncFailed', {
          message: String(res.error ?? res.errorMessage ?? ''),
        }),
      );
    } else if (typeof res.totalUsers === 'number') {
      ElMessage.success(
        t('attendance.dailyCheck.syncSuccess', {
          total: res.totalUsers,
          created: Number(res.newRecords ?? 0),
          updated: Number(res.updatedRecords ?? 0),
          skipped: Number(res.skippedUsers ?? 0),
        }),
      );
    } else {
      ElMessage.success(t('attendance.dailyCheck.syncSuccessPlain'));
    }
    await load();
  } finally {
    syncing.value = false;
  }
}

/* ---- 打卡录入弹窗（同员工同日覆盖更新，预填当天已有打卡） ---- */
const punchDialogVisible = ref(false);
const punchSaving = ref(false);
const punchForm = reactive<{ employeeId: number | null; times: string[] }>({
  employeeId: null,
  times: [''],
});

function prefillPunchTimes(employeeId: number | null): void {
  const existing = punches.value.find((p) => p.employeeId === employeeId);
  punchForm.times = existing && existing.punches.length ? [...existing.punches] : [''];
}

function openPunchDialog(employeeId?: number): void {
  punchForm.employeeId = employeeId ?? null;
  prefillPunchTimes(punchForm.employeeId);
  punchDialogVisible.value = true;
}

async function handleSavePunch(): Promise<void> {
  if (punchForm.employeeId === null) {
    ElMessage.warning(t('attendance.dailyCheck.employeeRequired'));
    return;
  }
  const times = [...new Set(punchForm.times.filter(Boolean))].sort();
  if (!times.length) {
    ElMessage.warning(t('attendance.dailyCheck.punchTimeRequired'));
    return;
  }
  punchSaving.value = true;
  try {
    await attendanceApi.savePunch({
      employeeId: punchForm.employeeId,
      workDate: date.value,
      punches: times,
    });
    ElMessage.success(t('attendance.dailyCheck.punchSaved'));
    punchDialogVisible.value = false;
    await load();
  } finally {
    punchSaving.value = false;
  }
}

onMounted(() => {
  void loadOptions();
  void load();
});
</script>

<template>
  <div class="space-y-5">
    <section class="bf-page-header">
      <div>
        <div class="flex items-center gap-2.5">
          <ClipboardCheck class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.dailyCheck.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.dailyCheck.subtitle') }}
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <el-button v-has-permi="['attendance:dingtalk:sync']" :loading="syncing" @click="handleSync">
          <RefreshCw class="w-4 h-4 mr-1.5" />
          {{ t('attendance.dailyCheck.syncDingTalk') }}
        </el-button>
        <el-button v-has-permi="['attendance:punch:write']" @click="openPunchDialog()">
          <Plus class="w-4 h-4 mr-1.5" />
          {{ t('attendance.dailyCheck.punchEntry') }}
        </el-button>
        <el-button
          v-has-permi="['attendance:check:run']"
          type="primary"
          :loading="running"
          @click="handleRun"
        >
          <Play class="w-4 h-4 mr-1.5" />
          {{ t('attendance.dailyCheck.runCheck') }}
        </el-button>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <el-date-picker
          v-model="date"
          type="date"
          value-format="YYYY-MM-DD"
          :clearable="false"
          :placeholder="t('attendance.dailyCheck.datePlaceholder')"
          class="!w-44"
          @change="load"
        />
        <el-tree-select
          v-model="departmentId"
          :data="departmentTree"
          :props="({ value: 'id', label: 'deptName', children: 'children' } as any)"
          check-strictly
          clearable
          :placeholder="t('attendance.allDepartments')"
          class="!w-56"
        />
        <el-switch
          v-model="onlyAbnormal"
          :active-text="t('attendance.dailyCheck.onlyAbnormal')"
        />
        <el-button @click="load">{{ t('common.refresh') }}</el-button>
        <span class="text-sm" style="color: var(--bf-text-muted);">
          {{
            t('attendance.dailyCheck.summary', {
              total: rows.length,
              normal: normalCount,
              abnormal: abnormalCount,
            })
          }}
        </span>
      </div>

      <el-table
        v-loading="loading"
        :data="filteredRows"
        row-key="employeeId"
        :row-class-name="rowClassName"
        class="w-full"
      >
        <el-table-column :label="t('attendance.employees.name')" min-width="130">
          <template #default="{ row }">
            <div class="font-medium">{{ row.employeeName }}</div>
            <div class="text-xs" style="color: var(--bf-text-muted);">
              {{ row.deptName || t('attendance.noDept') }}
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.status')" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 'NORMAL' ? 'success' : 'danger'" effect="light">
              {{
                row.status === 'NORMAL'
                  ? t('attendance.dailyCheck.statusNormal')
                  : t('attendance.dailyCheck.statusAbnormal')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.dailyCheck.scheduledHours')" width="100" align="center">
          <template #default="{ row }">{{ formatHours(row.scheduledHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.dailyCheck.actualHours')" width="100" align="center">
          <template #default="{ row }">{{ formatHours(row.actualHours) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.dailyCheck.segments')" min-width="300">
          <template #default="{ row }">
            <div
              v-for="(seg, index) in row.segments"
              :key="`${seg.label}-${index}`"
              class="text-sm leading-6"
              :class="seg.normal ? '' : 'segment-bad'"
            >
              {{ segmentLine(seg) }}
              <span v-if="seg.reason" class="segment-bad">{{ seg.reason }}</span>
            </div>
            <span v-if="!row.segments.length" style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column
          prop="reason"
          :label="t('attendance.dailyCheck.reason')"
          min-width="180"
          show-overflow-tooltip
        >
          <template #default="{ row }">
            <span :class="row.status === 'ABNORMAL' ? 'segment-bad' : ''">
              {{ row.reason || '-' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="110" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:punch:write']"
              link
              type="primary"
              size="small"
              @click="openPunchDialog(row.employeeId)"
            >
              {{ t('attendance.dailyCheck.punchEntry') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!filteredRows.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.dailyCheck.empty') }}
      </p>
    </section>

    <el-dialog
      v-model="punchDialogVisible"
      :title="t('attendance.dailyCheck.punchDialogTitle')"
      width="480px"
      destroy-on-close
    >
      <el-form :model="punchForm" label-position="top">
        <el-form-item :label="t('attendance.scheduling.employee')">
          <el-select
            v-model="punchForm.employeeId"
            filterable
            clearable
            :placeholder="t('attendance.scheduling.selectEmployee')"
            class="w-full"
            @change="prefillPunchTimes"
          >
            <el-option
              v-for="emp in punchEmployeeOptions"
              :key="emp.id"
              :value="emp.id"
              :label="emp.deptName ? `${emp.name}（${emp.deptName}）` : emp.name"
            />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('attendance.dailyCheck.punchDate')">
          <el-input :model-value="date" disabled class="w-full" />
        </el-form-item>
        <el-form-item :label="t('attendance.dailyCheck.punchTimes')">
          <div class="w-full space-y-2">
            <div v-for="(_, index) in punchForm.times" :key="index" class="flex items-center gap-2">
              <el-time-picker
                v-model="punchForm.times[index]"
                value-format="HH:mm:ss"
                format="HH:mm:ss"
                :placeholder="t('attendance.dailyCheck.punchTimePlaceholder')"
                class="flex-1"
              />
              <el-button
                link
                type="danger"
                :disabled="punchForm.times.length <= 1"
                @click="punchForm.times.splice(index, 1)"
              >
                <Trash2 class="w-4 h-4" />
              </el-button>
            </div>
            <el-button link type="primary" @click="punchForm.times.push('')">
              <Plus class="w-3.5 h-3.5 mr-1" />
              {{ t('attendance.dailyCheck.addPunchTime') }}
            </el-button>
          </div>
        </el-form-item>
        <p class="text-xs" style="color: var(--bf-text-muted);">
          {{ t('attendance.dailyCheck.punchHint') }}
        </p>
      </el-form>
      <template #footer>
        <el-button @click="punchDialogVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="punchSaving" @click="handleSavePunch">
          {{ t('common.save') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.segment-bad {
  color: #dc2626;
  font-weight: 600;
}
:deep(.el-table__row.abnormal-row) {
  background-color: rgba(220, 38, 38, 0.06);
}
</style>
