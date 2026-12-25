<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage } from 'element-plus';
import { ArrowLeftRight, RefreshCw } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { OvertimeConversionRow } from '@/api/attendance/types';

defineOptions({ name: 'OvertimeConversionView' });

const { t } = useI18n();

type StatusFilter = 'ALL' | 'PENDING' | 'DECIDED';
type DecideMode = 'COMP_OFF' | 'WORK_HOURS' | 'SPLIT';

const statusFilter = ref<StatusFilter>('PENDING');
const rows = ref<OvertimeConversionRow[]>([]);
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const current = ref<OvertimeConversionRow | null>(null);

const decide = reactive<{ mode: DecideMode; compOffHours: number; workHours: number }>({
  mode: 'COMP_OFF',
  compOffHours: 0,
  workHours: 0,
});

function isPending(row: OvertimeConversionRow): boolean {
  return (row.status || '').toUpperCase() === 'PENDING';
}

const subTypeLabel = computed<Record<string, string>>(() => ({
  WEEKDAY: t('attendance.overtimeConversions.subWeekday'),
  WEEKEND: t('attendance.overtimeConversions.subWeekend'),
  HOLIDAY: t('attendance.overtimeConversions.subHoliday'),
}));
const subTypeTag: Record<string, 'info' | 'warning' | 'danger'> = {
  WEEKDAY: 'info',
  WEEKEND: 'warning',
  HOLIDAY: 'danger',
};
const modeLabel = computed<Record<string, string>>(() => ({
  COMP_OFF: t('attendance.overtimeConversions.modeCompOff'),
  WORK_HOURS: t('attendance.overtimeConversions.modeWorkHours'),
  SPLIT: t('attendance.overtimeConversions.modeSplit'),
}));

async function load(): Promise<void> {
  loading.value = true;
  try {
    rows.value = await attendanceApi.listOvertimeConversions(
      statusFilter.value === 'ALL' ? undefined : statusFilter.value,
    );
  } finally {
    loading.value = false;
  }
}

function openDecide(row: OvertimeConversionRow): void {
  current.value = row;
  decide.mode = 'COMP_OFF';
  decide.compOffHours = Number(row.overtimeHours) || 0;
  decide.workHours = 0;
  dialogVisible.value = true;
}

function onModeChange(): void {
  const total = Number(current.value?.overtimeHours) || 0;
  if (decide.mode === 'COMP_OFF') {
    decide.compOffHours = total;
    decide.workHours = 0;
  } else if (decide.mode === 'WORK_HOURS') {
    decide.compOffHours = 0;
    decide.workHours = total;
  }
}

const splitError = computed(() => {
  if (decide.mode !== 'SPLIT' || !current.value) return '';
  const total = Number(current.value.overtimeHours) || 0;
  const sum = (Number(decide.compOffHours) || 0) + (Number(decide.workHours) || 0);
  if (Math.abs(sum - total) > 0.01) {
    return t('attendance.overtimeConversions.splitError', { sum, total });
  }
  return '';
});

/** 折算预览：转调休部分按本行倍率折算（ratioApplied 缺失时按 1）。 */
const previewCompOff = computed(() => {
  const ratio = Number(current.value?.ratioApplied) || 1;
  return Math.round((Number(decide.compOffHours) || 0) * ratio * 100) / 100;
});

async function submitDecide(): Promise<void> {
  if (!current.value) return;
  if (decide.mode === 'SPLIT' && splitError.value) {
    ElMessage.warning(splitError.value);
    return;
  }
  saving.value = true;
  try {
    await attendanceApi.decideOvertimeConversion(current.value.id, {
      mode: decide.mode,
      compOffOvertimeHours: Number(decide.compOffHours) || 0,
      workOvertimeHours: Number(decide.workHours) || 0,
    });
    ElMessage.success(t('attendance.overtimeConversions.decidedSuccess'));
    dialogVisible.value = false;
    await load();
  } finally {
    saving.value = false;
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
          <ArrowLeftRight class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">
            {{ t('attendance.overtimeConversions.title') }}
          </h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.overtimeConversions.subtitle') }}
        </p>
      </div>
      <el-button :loading="loading" @click="load">
        <RefreshCw class="w-4 h-4 mr-1.5" />
        {{ t('common.refresh') }}
      </el-button>
    </section>

    <section class="bf-card p-5 space-y-4">
      <el-radio-group v-model="statusFilter" @change="load">
        <el-radio-button value="PENDING">
          {{ t('attendance.overtimeConversions.statusPending') }}
        </el-radio-button>
        <el-radio-button value="DECIDED">
          {{ t('attendance.overtimeConversions.statusDecided') }}
        </el-radio-button>
        <el-radio-button value="ALL">
          {{ t('attendance.overtimeConversions.statusAll') }}
        </el-radio-button>
      </el-radio-group>

      <el-table v-loading="loading" :data="rows" row-key="id" class="w-full">
        <el-table-column :label="t('attendance.overtimeConversions.employee')" width="120">
          <template #default="{ row }">{{ row.employeeName || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.department')" width="130">
          <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.overtimeDate')" width="130">
          <template #default="{ row }">{{ row.overtimeDate || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.overtimeHours')" width="110">
          <template #default="{ row }">{{ row.overtimeHours }} {{ t('attendance.hoursUnit') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.subType')" width="140">
          <template #default="{ row }">
            <el-tag v-if="row.subType" :type="subTypeTag[row.subType] ?? 'info'" effect="light">
              {{ subTypeLabel[row.subType] ?? row.subType }}
            </el-tag>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.mode')" width="140">
          <template #default="{ row }">
            <span v-if="row.mode">{{ modeLabel[row.mode] ?? row.mode }}</span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.status')" width="110">
          <template #default="{ row }">
            <el-tag :type="isPending(row as any) ? 'warning' : 'success'" effect="light">
              {{
                isPending(row as any)
                  ? t('attendance.overtimeConversions.statusPending')
                  : t('attendance.overtimeConversions.statusDecided')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.compOffHours')" width="120">
          <template #default="{ row }">
            <span v-if="row.compOffHours !== null && row.compOffHours !== undefined">
              {{ row.compOffHours }} {{ t('attendance.hoursUnit') }}
            </span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.workHours')" width="120">
          <template #default="{ row }">
            <span v-if="row.workHours !== null && row.workHours !== undefined">
              {{ row.workHours }} {{ t('attendance.hoursUnit') }}
            </span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.ratioApplied')" width="90">
          <template #default="{ row }">
            <span v-if="row.ratioApplied !== null && row.ratioApplied !== undefined">
              ×{{ row.ratioApplied }}
            </span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.decidedBy')" width="120">
          <template #default="{ row }">{{ row.decidedByName || row.decidedBy || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.decidedAt')" width="180">
          <template #default="{ row }">{{ row.decidedAt || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimeConversions.expiresAt')" width="150">
          <template #default="{ row }">{{ row.expiresAt || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="110" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="isPending(row as any)"
              v-has-permi="['attendance:overtime-conversion:decide']"
              type="primary"
              size="small"
              @click="openDecide(row as any)"
            >
              {{ t('attendance.overtimeConversions.decideAction') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!rows.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{
          statusFilter === 'PENDING'
            ? t('attendance.overtimeConversions.emptyPending')
            : statusFilter === 'DECIDED'
              ? t('attendance.overtimeConversions.emptyDecided')
              : t('attendance.overtimeConversions.emptyAll')
        }}
      </p>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="t('attendance.overtimeConversions.decideTitle')"
      width="520px"
      destroy-on-close
    >
      <template v-if="current">
        <p class="text-sm mb-4" style="color: var(--bf-text-secondary);">
          {{
            t('attendance.overtimeConversions.decideSummary', {
              name: current.employeeName || '-',
              dept: current.deptName || t('attendance.noDept'),
              date: current.overtimeDate || '-',
              subType: current.subType ? (subTypeLabel[current.subType] ?? current.subType) : '-',
              hours: current.overtimeHours,
            })
          }}
        </p>
        <el-form label-position="top">
          <el-form-item :label="t('attendance.overtimeConversions.decideMode')">
            <el-radio-group v-model="decide.mode" @change="onModeChange">
              <el-radio value="COMP_OFF">{{ t('attendance.overtimeConversions.modeCompOff') }}</el-radio>
              <el-radio value="WORK_HOURS">
                {{ t('attendance.overtimeConversions.modeWorkHours') }}
              </el-radio>
              <el-radio value="SPLIT">{{ t('attendance.overtimeConversions.modeSplit') }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <template v-if="decide.mode === 'SPLIT'">
            <div class="grid grid-cols-1 sm:grid-cols-2 gap-x-4">
              <el-form-item :label="t('attendance.overtimeConversions.splitCompOff')">
                <el-input-number
                  v-model="decide.compOffHours"
                  :min="0"
                  :max="Number(current.overtimeHours) || 0"
                  :step="0.5"
                  :precision="2"
                  :controls="false"
                  class="w-full"
                />
              </el-form-item>
              <el-form-item :label="t('attendance.overtimeConversions.splitWorkHours')">
                <el-input-number
                  v-model="decide.workHours"
                  :min="0"
                  :max="Number(current.overtimeHours) || 0"
                  :step="0.5"
                  :precision="2"
                  :controls="false"
                  class="w-full"
                />
              </el-form-item>
            </div>
            <p v-if="splitError" class="text-sm" style="color: var(--el-color-danger);">
              {{ splitError }}
            </p>
            <p v-else class="text-sm" style="color: var(--bf-text-muted);">
              {{ t('attendance.overtimeConversions.splitHint', { total: current.overtimeHours }) }}
            </p>
          </template>
          <p v-else class="text-sm" style="color: var(--bf-text-muted);">
            {{
              decide.mode === 'COMP_OFF'
                ? t('attendance.overtimeConversions.allCompOffHint', {
                    hours: current.overtimeHours,
                  })
                : t('attendance.overtimeConversions.allWorkHoursHint', {
                    hours: current.overtimeHours,
                  })
            }}
          </p>
          <p v-if="decide.compOffHours > 0" class="text-sm mt-2" style="color: var(--bf-text-secondary);">
            {{
              t('attendance.overtimeConversions.previewCompOff', {
                compOff: decide.compOffHours,
                ratio: current.ratioApplied ?? 1,
                result: previewCompOff,
              })
            }}
          </p>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button
          type="primary"
          :loading="saving"
          :disabled="decide.mode === 'SPLIT' && !!splitError"
          @click="submitDecide"
        >
          {{ t('attendance.overtimeConversions.confirmDecide') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
