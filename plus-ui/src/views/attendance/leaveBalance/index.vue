<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { RefreshCw, Wallet } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { HolidayBalanceRow, LeaveBalanceRow } from '@/api/attendance/types';

defineOptions({ name: 'LeaveBalanceView' });

const { t } = useI18n();

const year = ref(new Date().getFullYear());
const activeTab = ref<'holiday' | 'general'>('holiday');
const holidayRows = ref<HolidayBalanceRow[]>([]);
const generalRows = ref<LeaveBalanceRow[]>([]);
const loading = ref(false);
const recalculating = ref<'holiday' | 'general' | null>(null);

// 通用余额前端筛选：员工姓名关键字 + 假期类型
const employeeKeyword = ref('');
const leaveTypeFilter = ref<string>('');

const leaveTypeOptions = computed(() => {
  const seen = new Map<string, string>();
  for (const row of generalRows.value) {
    if (!seen.has(row.leaveTypeCode)) {
      seen.set(row.leaveTypeCode, row.leaveTypeName || row.leaveTypeCode);
    }
  }
  return [...seen.entries()].map(([code, name]) => ({ code, name }));
});

const filteredGeneralRows = computed(() => {
  const keyword = employeeKeyword.value.trim();
  return generalRows.value.filter((row) => {
    if (leaveTypeFilter.value && row.leaveTypeCode !== leaveTypeFilter.value) return false;
    if (keyword && !row.name.includes(keyword)) return false;
    return true;
  });
});

async function load(): Promise<void> {
  loading.value = true;
  try {
    const [holidayRes, generalRes] = await Promise.allSettled([
      attendanceApi.listHolidayBalances(year.value),
      attendanceApi.listLeaveBalances(year.value),
    ]);
    if (holidayRes.status === 'fulfilled') holidayRows.value = holidayRes.value;
    if (generalRes.status === 'fulfilled') generalRows.value = generalRes.value;
  } finally {
    loading.value = false;
  }
}

async function handleRecalculate(kind: 'holiday' | 'general'): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t(
        kind === 'holiday'
          ? 'attendance.leaveBalances.recalculateHolidayConfirm'
          : 'attendance.leaveBalances.recalculateGeneralConfirm',
        { year: year.value },
      ),
      t('attendance.leaveBalances.recalculateTitle'),
      {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  recalculating.value = kind;
  try {
    if (kind === 'holiday') {
      await attendanceApi.recalculateHolidayBalances(year.value);
    } else {
      await attendanceApi.recalculateLeaveBalances(year.value);
    }
    ElMessage.success(t('attendance.leaveBalances.recalculateSuccess'));
    await load();
  } finally {
    recalculating.value = null;
  }
}

onMounted(() => {
  void load();
});
</script>

<template>
  <div class="space-y-5">
    <section class="bf-page-header">
      <div>
        <div class="flex items-center gap-2.5">
          <Wallet class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.leaveBalances.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.leaveBalances.subtitle') }}
        </p>
      </div>
      <div class="flex items-center gap-2">
        <el-button :loading="loading" @click="load">
          <RefreshCw class="w-4 h-4 mr-1.5" />
          {{ t('common.refresh') }}
        </el-button>
        <el-button
          v-has-permi="['attendance:leave-balance:write']"
          type="primary"
          :loading="recalculating === 'holiday'"
          :disabled="recalculating !== null"
          @click="handleRecalculate('holiday')"
        >
          {{ t('attendance.leaveBalances.recalculateHoliday') }}
        </el-button>
        <el-button
          v-has-permi="['attendance:leave-balance:write']"
          :loading="recalculating === 'general'"
          :disabled="recalculating !== null"
          @click="handleRecalculate('general')"
        >
          {{ t('attendance.leaveBalances.recalculateGeneral') }}
        </el-button>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.leaveBalances.year') }}
        </span>
        <el-input-number
          v-model="year"
          :controls="false"
          :min="2000"
          :max="2100"
          class="!w-28"
          @change="load"
        />
        <template v-if="activeTab === 'general'">
          <el-input
            v-model="employeeKeyword"
            clearable
            class="!w-48"
            :placeholder="t('attendance.leaveBalances.employeeSearchPlaceholder')"
          />
          <el-select
            v-model="leaveTypeFilter"
            clearable
            class="!w-48"
            :placeholder="t('attendance.leaveBalances.allLeaveTypes')"
          >
            <el-option
              v-for="option in leaveTypeOptions"
              :key="option.code"
              :value="option.code"
              :label="option.name"
            />
          </el-select>
        </template>
      </div>

      <el-tabs v-model="activeTab">
        <el-tab-pane :label="t('attendance.leaveBalances.holidayTab')" name="holiday">
          <el-table v-loading="loading" :data="holidayRows" row-key="employeeId" class="w-full">
            <el-table-column prop="name" :label="t('attendance.leaveBalances.employee')" width="130" />
            <el-table-column :label="t('attendance.leaveBalances.department')" width="140">
              <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.annualTotal')" min-width="170">
              <template #default="{ row }">
                {{ row.annualTotal }} {{ t('attendance.hoursUnit') }} /
                {{ row.annualTotalDays }} {{ t('attendance.leaveBalances.daysUnit') }}
              </template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.annualUsed')" width="130">
              <template #default="{ row }">{{ row.annualUsed }} {{ t('attendance.hoursUnit') }}</template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.annualRemaining')" min-width="170">
              <template #default="{ row }">
                {{ row.annualRemaining }} {{ t('attendance.hoursUnit') }} /
                {{ row.annualRemainingDays }} {{ t('attendance.leaveBalances.daysUnit') }}
              </template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.sickUsed')" width="130">
              <template #default="{ row }">{{ row.sickUsed }} {{ t('attendance.hoursUnit') }}</template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.personalUsed')" width="130">
              <template #default="{ row }">
                {{ row.personalUsed }} {{ t('attendance.hoursUnit') }}
              </template>
            </el-table-column>
          </el-table>
          <p v-if="!holidayRows.length && !loading" class="text-sm mt-3" style="color: var(--bf-text-muted);">
            {{ t('attendance.leaveBalances.holidayEmpty', { year }) }}
          </p>
        </el-tab-pane>

        <el-tab-pane :label="t('attendance.leaveBalances.generalTab')" name="general">
          <p class="text-sm mb-3" style="color: var(--bf-text-muted);">
            {{ t('attendance.leaveBalances.generalHint') }}
          </p>
          <el-table
            v-loading="loading"
            :data="filteredGeneralRows"
            :row-key="(row: LeaveBalanceRow) => `${row.employeeId}-${row.leaveTypeCode}`"
            class="w-full"
          >
            <el-table-column prop="name" :label="t('attendance.leaveBalances.employee')" width="130" />
            <el-table-column :label="t('attendance.leaveBalances.department')" width="140">
              <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.leaveType')" min-width="160">
              <template #default="{ row }">
                {{ row.leaveTypeName || row.leaveTypeCode }}
                <span style="color: var(--bf-text-muted);">({{ row.leaveTypeCode }})</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.totalHours')" width="140">
              <template #default="{ row }">{{ row.totalHours }} {{ t('attendance.hoursUnit') }}</template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.usedHours')" width="140">
              <template #default="{ row }">{{ row.usedHours }} {{ t('attendance.hoursUnit') }}</template>
            </el-table-column>
            <el-table-column :label="t('attendance.leaveBalances.remainingHours')" width="140">
              <template #default="{ row }">
                {{ row.remainingHours }} {{ t('attendance.hoursUnit') }}
              </template>
            </el-table-column>
          </el-table>
          <p
            v-if="!filteredGeneralRows.length && !loading"
            class="text-sm mt-3"
            style="color: var(--bf-text-muted);"
          >
            {{ t('attendance.leaveBalances.generalEmpty', { year }) }}
          </p>
        </el-tab-pane>
      </el-tabs>
    </section>
  </div>
</template>
