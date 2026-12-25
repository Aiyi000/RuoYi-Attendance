<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage } from 'element-plus';
import { RefreshCw } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { AttDepartmentOption, DingTalkStatus, SyncRun } from '@/api/attendance/types';

defineOptions({ name: 'DingTalkSyncView' });

const { t } = useI18n();

type SyncAction = 'people' | 'attendance' | 'leaveStatus' | 'pushBalance';

/** 本地日期 yyyy-MM-dd（不用 toISOString，避免时区偏移一天）。 */
function formatLocalDate(date: Date): string {
  const pad = (value: number) => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}
function daysAgo(days: number): string {
  const date = new Date();
  date.setDate(date.getDate() - days);
  return formatLocalDate(date);
}

const status = ref<DingTalkStatus | null>(null);
const statusLoading = ref(false);
const departments = ref<AttDepartmentOption[]>([]);
const running = ref<SyncAction | null>(null);

const peopleGroupId = ref('');
const peopleResult = ref<Record<string, unknown> | null>(null);

const attendanceRange = ref<[string, string]>([daysAgo(2), daysAgo(0)]);
const attendanceDept = ref('');
const attendanceResult = ref<Record<string, unknown> | null>(null);

const leaveStatusRange = ref<[string, string]>([daysAgo(30), daysAgo(0)]);
const leaveStatusResult = ref<Record<string, unknown> | null>(null);

const pushYear = ref(new Date().getFullYear());
const pushResult = ref<Record<string, unknown> | null>(null);

const runs = ref<SyncRun[]>([]);
const runsTotal = ref(0);
const runsPage = ref(1);
const runsSize = ref(10);
const runsLoading = ref(false);

const attendanceFailed = computed(
  () => String(attendanceResult.value?.status ?? '').toUpperCase() === 'FAILED',
);

/** 结果 Map 的已知字段文案；未知字段原样展示键名。 */
const resultLabels = computed<Record<string, string>>(() => ({
  source: t('attendance.dingtalk.resultSource'),
  groupId: t('attendance.dingtalk.resultGroupId'),
  total: t('attendance.dingtalk.resultTotal'),
  created: t('attendance.dingtalk.resultCreated'),
  updated: t('attendance.dingtalk.resultUpdated'),
  departmentsCreated: t('attendance.dingtalk.resultDepartmentsCreated'),
  status: t('common.status'),
  start: t('attendance.dingtalk.startDate'),
  end: t('attendance.dingtalk.endDate'),
  dept: t('attendance.dingtalk.department'),
  triggeredBy: t('attendance.dingtalk.triggeredBy'),
  totalUsers: t('attendance.dingtalk.totalUsers'),
  successCount: t('attendance.dingtalk.successCount'),
  failCount: t('attendance.dingtalk.failCount'),
  newRecords: t('attendance.dingtalk.newRecords'),
  updatedRecords: t('attendance.dingtalk.updatedRecords'),
  skippedUsers: t('attendance.dingtalk.skippedUsers'),
  durationMs: t('attendance.dingtalk.durationMs'),
  error: t('attendance.dingtalk.errorMessage'),
  checked: t('attendance.dingtalk.resultChecked'),
  leavesCreated: t('attendance.dingtalk.resultLeavesCreated'),
  year: t('attendance.dingtalk.year'),
  pushed: t('attendance.dingtalk.resultPushed'),
}));

function resultEntries(result: Record<string, unknown> | null): Array<[string, string]> {
  if (!result) return [];
  return Object.entries(result)
    .filter(([key, value]) => key !== 'employeeIds' && value !== null && value !== undefined)
    .map(([key, value]) => [
      resultLabels.value[key] ?? key,
      typeof value === 'object' ? JSON.stringify(value) : String(value),
    ]);
}

async function loadStatus(): Promise<void> {
  statusLoading.value = true;
  try {
    status.value = await attendanceApi.getDingTalkStatus();
  } finally {
    statusLoading.value = false;
  }
}

async function loadDepartments(): Promise<void> {
  try {
    departments.value = await attendanceApi.listDepartmentOptions();
  } catch {
    departments.value = [];
  }
}

async function loadRuns(): Promise<void> {
  runsLoading.value = true;
  try {
    const page = await attendanceApi.listDingTalkSyncRuns(runsPage.value, runsSize.value);
    runs.value = page.records;
    runsTotal.value = page.total;
  } finally {
    runsLoading.value = false;
  }
}

function onRunsPageChange(page: number): void {
  runsPage.value = page;
  void loadRuns();
}
function onRunsSizeChange(size: number): void {
  runsSize.value = size;
  runsPage.value = 1;
  void loadRuns();
}

async function handleSyncPeople(): Promise<void> {
  running.value = 'people';
  try {
    peopleResult.value = await attendanceApi.syncDingTalkPeople(
      peopleGroupId.value.trim() || undefined,
    );
    ElMessage.success(t('attendance.dingtalk.peopleSyncSuccess'));
  } finally {
    running.value = null;
  }
}

async function handleSyncAttendance(): Promise<void> {
  const [start, end] = attendanceRange.value ?? [];
  if (!start || !end) {
    ElMessage.warning(t('attendance.dingtalk.rangeRequired'));
    return;
  }
  running.value = 'attendance';
  try {
    // 失败时 HTTP 仍 200，靠返回体 status=FAILED 区分（后端原口径）
    attendanceResult.value = await attendanceApi.syncDingTalkAttendance(
      start,
      end,
      attendanceDept.value.trim() || undefined,
    );
    if (attendanceFailed.value) {
      ElMessage.error(t('attendance.dingtalk.attendanceSyncFailed'));
    } else {
      ElMessage.success(t('attendance.dingtalk.attendanceSyncSuccess'));
    }
    runsPage.value = 1;
    await loadRuns();
  } finally {
    running.value = null;
  }
}

async function handleSyncLeaveStatus(): Promise<void> {
  const [start, end] = leaveStatusRange.value ?? [];
  if (!start || !end) {
    ElMessage.warning(t('attendance.dingtalk.rangeRequired'));
    return;
  }
  running.value = 'leaveStatus';
  try {
    leaveStatusResult.value = await attendanceApi.syncDingTalkLeaveStatus(start, end);
    ElMessage.success(t('attendance.dingtalk.leaveStatusSyncSuccess'));
  } finally {
    running.value = null;
  }
}

async function handlePushBalance(): Promise<void> {
  running.value = 'pushBalance';
  try {
    pushResult.value = await attendanceApi.pushDingTalkHolidayBalance(pushYear.value);
    ElMessage.success(t('attendance.dingtalk.pushBalanceSuccess'));
  } finally {
    running.value = null;
  }
}

onMounted(() => {
  void loadStatus();
  void loadDepartments();
  void loadRuns();
});
</script>

<template>
  <div class="space-y-5">
    <section class="bf-page-header">
      <div>
        <div class="flex items-center gap-2.5">
          <RefreshCw class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.dingtalk.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.dingtalk.subtitle') }}
        </p>
      </div>
      <el-button :loading="statusLoading || runsLoading" @click="loadStatus(); loadRuns()">
        <RefreshCw class="w-4 h-4 mr-1.5" />
        {{ t('common.refresh') }}
      </el-button>
    </section>

    <section v-loading="statusLoading" class="bf-card p-5 space-y-3">
      <h2 class="text-base font-semibold">{{ t('attendance.dingtalk.statusTitle') }}</h2>
      <div v-if="status" class="flex flex-wrap items-center gap-x-6 gap-y-2 text-sm">
        <span class="flex items-center gap-2">
          <span style="color: var(--bf-text-secondary);">{{ t('attendance.dingtalk.mode') }}</span>
          <el-tag :type="status.mockMode ? 'warning' : 'success'" effect="light">
            {{
              status.mockMode
                ? t('attendance.dingtalk.modeMock')
                : t('attendance.dingtalk.modeReal')
            }}
          </el-tag>
        </span>
        <span>
          <span style="color: var(--bf-text-secondary);">
            {{ t('attendance.dingtalk.provider') }}：
          </span>
          {{ status.provider }}
        </span>
        <span>
          <span style="color: var(--bf-text-secondary);">
            {{ t('attendance.dingtalk.configured') }}：
          </span>
          {{ status.configured ? t('common.yes') : t('common.no') }}
        </span>
      </div>
      <p v-if="status?.note" class="text-sm" style="color: var(--bf-text-muted);">
        {{ status.note }}
      </p>
    </section>

    <div class="grid grid-cols-1 xl:grid-cols-2 gap-5">
      <section class="bf-card p-5 space-y-4">
        <div>
          <h2 class="text-base font-semibold">{{ t('attendance.dingtalk.peopleTitle') }}</h2>
          <p class="text-sm mt-1" style="color: var(--bf-text-muted);">
            {{ t('attendance.dingtalk.peopleHint') }}
          </p>
        </div>
        <div class="flex flex-wrap items-center gap-3">
          <el-input
            v-model="peopleGroupId"
            clearable
            class="!w-64"
            :placeholder="t('attendance.dingtalk.peopleGroupIdPlaceholder')"
          />
          <el-button
            v-has-permi="['attendance:dingtalk:sync']"
            type="primary"
            :loading="running === 'people'"
            :disabled="running !== null"
            @click="handleSyncPeople"
          >
            {{ t('attendance.dingtalk.peopleAction') }}
          </el-button>
        </div>
        <dl v-if="peopleResult" class="text-sm space-y-1">
          <div v-for="[label, value] in resultEntries(peopleResult)" :key="label" class="flex gap-2">
            <dt style="color: var(--bf-text-secondary);">{{ label }}：</dt>
            <dd class="break-all">{{ value }}</dd>
          </div>
        </dl>
      </section>

      <section class="bf-card p-5 space-y-4">
        <div>
          <h2 class="text-base font-semibold">{{ t('attendance.dingtalk.attendanceTitle') }}</h2>
          <p class="text-sm mt-1" style="color: var(--bf-text-muted);">
            {{ t('attendance.dingtalk.attendanceHint') }}
          </p>
        </div>
        <div class="flex flex-wrap items-center gap-3">
          <el-date-picker
            v-model="attendanceRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            :start-placeholder="t('attendance.dingtalk.startDate')"
            :end-placeholder="t('attendance.dingtalk.endDate')"
            class="!w-72"
          />
          <el-select
            v-model="attendanceDept"
            filterable
            allow-create
            clearable
            class="!w-48"
            :placeholder="t('attendance.dingtalk.deptPlaceholder')"
          >
            <el-option
              v-for="dept in departments"
              :key="dept.id"
              :value="dept.deptName"
              :label="dept.deptName"
            />
          </el-select>
          <el-button
            v-has-permi="['attendance:dingtalk:sync']"
            type="primary"
            :loading="running === 'attendance'"
            :disabled="running !== null"
            @click="handleSyncAttendance"
          >
            {{ t('attendance.dingtalk.attendanceAction') }}
          </el-button>
        </div>
        <template v-if="attendanceResult">
          <el-tag :type="attendanceFailed ? 'danger' : 'success'" effect="light">
            {{
              attendanceFailed
                ? t('attendance.dingtalk.resultFailed')
                : t('attendance.dingtalk.resultSuccess')
            }}
          </el-tag>
          <dl class="text-sm space-y-1">
            <div
              v-for="[label, value] in resultEntries(attendanceResult)"
              :key="label"
              class="flex gap-2"
            >
              <dt style="color: var(--bf-text-secondary);">{{ label }}：</dt>
              <dd class="break-all">{{ value }}</dd>
            </div>
          </dl>
        </template>
      </section>

      <section class="bf-card p-5 space-y-4">
        <div>
          <h2 class="text-base font-semibold">{{ t('attendance.dingtalk.leaveStatusTitle') }}</h2>
          <p class="text-sm mt-1" style="color: var(--bf-text-muted);">
            {{ t('attendance.dingtalk.leaveStatusHint') }}
          </p>
        </div>
        <div class="flex flex-wrap items-center gap-3">
          <el-date-picker
            v-model="leaveStatusRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            :start-placeholder="t('attendance.dingtalk.startDate')"
            :end-placeholder="t('attendance.dingtalk.endDate')"
            class="!w-72"
          />
          <el-button
            v-has-permi="['attendance:dingtalk:admin']"
            type="primary"
            :loading="running === 'leaveStatus'"
            :disabled="running !== null"
            @click="handleSyncLeaveStatus"
          >
            {{ t('attendance.dingtalk.leaveStatusAction') }}
          </el-button>
        </div>
        <dl v-if="leaveStatusResult" class="text-sm space-y-1">
          <div
            v-for="[label, value] in resultEntries(leaveStatusResult)"
            :key="label"
            class="flex gap-2"
          >
            <dt style="color: var(--bf-text-secondary);">{{ label }}：</dt>
            <dd class="break-all">{{ value }}</dd>
          </div>
        </dl>
      </section>

      <section class="bf-card p-5 space-y-4">
        <div>
          <h2 class="text-base font-semibold">{{ t('attendance.dingtalk.pushBalanceTitle') }}</h2>
          <p class="text-sm mt-1" style="color: var(--bf-text-muted);">
            {{ t('attendance.dingtalk.pushBalanceHint') }}
          </p>
        </div>
        <div class="flex flex-wrap items-center gap-3">
          <span class="text-sm" style="color: var(--bf-text-secondary);">
            {{ t('attendance.dingtalk.year') }}
          </span>
          <el-input-number
            v-model="pushYear"
            :controls="false"
            :min="2000"
            :max="2100"
            class="!w-28"
          />
          <el-button
            v-has-permi="['attendance:dingtalk:admin']"
            type="primary"
            :loading="running === 'pushBalance'"
            :disabled="running !== null"
            @click="handlePushBalance"
          >
            {{ t('attendance.dingtalk.pushBalanceAction') }}
          </el-button>
        </div>
        <dl v-if="pushResult" class="text-sm space-y-1">
          <div v-for="[label, value] in resultEntries(pushResult)" :key="label" class="flex gap-2">
            <dt style="color: var(--bf-text-secondary);">{{ label }}：</dt>
            <dd class="break-all">{{ value }}</dd>
          </div>
        </dl>
      </section>
    </div>

    <section class="bf-card p-5 space-y-4">
      <h2 class="text-base font-semibold">{{ t('attendance.dingtalk.runsTitle') }}</h2>
      <el-table v-loading="runsLoading" :data="runs" row-key="id" class="w-full">
        <el-table-column :label="t('attendance.dingtalk.range')" width="210">
          <template #default="{ row }">{{ row.startDate || '-' }} ~ {{ row.endDate || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.dingtalk.department')" width="130">
          <template #default="{ row }">
            {{ row.deptName || t('attendance.dingtalk.allDepartmentsShort') }}
          </template>
        </el-table-column>
        <el-table-column :label="t('common.status')" width="110">
          <template #default="{ row }">
            <el-tag
              :type="(row.status || '').toUpperCase() === 'SUCCESS' ? 'success' : 'danger'"
              effect="light"
            >
              {{
                (row.status || '').toUpperCase() === 'SUCCESS'
                  ? t('attendance.dingtalk.resultSuccess')
                  : t('attendance.dingtalk.resultFailed')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="totalUsers" :label="t('attendance.dingtalk.totalUsers')" width="90" />
        <el-table-column prop="successCount" :label="t('attendance.dingtalk.successCount')" width="90" />
        <el-table-column prop="failCount" :label="t('attendance.dingtalk.failCount')" width="90" />
        <el-table-column prop="newRecords" :label="t('attendance.dingtalk.newRecords')" width="90" />
        <el-table-column
          prop="updatedRecords"
          :label="t('attendance.dingtalk.updatedRecords')"
          width="90"
        />
        <el-table-column prop="skippedUsers" :label="t('attendance.dingtalk.skippedUsers')" width="90" />
        <el-table-column :label="t('attendance.dingtalk.durationMs')" width="110">
          <template #default="{ row }">
            <span v-if="row.durationMs !== null && row.durationMs !== undefined">
              {{ row.durationMs }} ms
            </span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.dingtalk.triggeredBy')" width="110">
          <template #default="{ row }">{{ row.triggeredBy || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.dingtalk.operator')" width="120">
          <template #default="{ row }">{{ row.operatorName || row.operatorId || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('common.createdAt')" width="180">
          <template #default="{ row }">{{ row.createdAt || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.dingtalk.errorMessage')" min-width="220">
          <template #default="{ row }">
            <span v-if="row.errorMessage" class="break-all">{{ row.errorMessage }}</span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!runs.length && !runsLoading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.dingtalk.runsEmpty') }}
      </p>

      <el-pagination
        v-if="runsTotal > 0"
        :current-page="runsPage"
        :page-size="runsSize"
        :total="runsTotal"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @current-change="onRunsPageChange"
        @size-change="onRunsSizeChange"
      />
    </section>
  </div>
</template>
