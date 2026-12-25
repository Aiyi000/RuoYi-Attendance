<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage } from 'element-plus';
import { RefreshCw, SlidersHorizontal } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import { useAuthStore } from '@/stores/auth';
import type { OvertimePolicyRow } from '@/api/attendance/types';

defineOptions({ name: 'OvertimePolicyView' });

const { t } = useI18n();
const authStore = useAuthStore();

const rows = ref<OvertimePolicyRow[]>([]);
const loading = ref(false);
const savingGroupId = ref<number | null>(null);

// 写权限决定行内控件是否可编辑（按钮另有 v-permission 兜底隐藏）
const canWrite = computed(() => authStore.hasPermission('attendance:overtime-policy:write'));

// 转换模式文案与考勤组页共用同一组键，避免两处口径漂移
const convertModeOptions = computed(() => [
  { value: 'AUTO_COMP_OFF', label: t('attendance.groups.modeAutoCompOff') },
  { value: 'AUTO_WORK_HOURS', label: t('attendance.groups.modeAutoWorkHours') },
  { value: 'MANUAL', label: t('attendance.groups.modeManual') },
]);

async function load(): Promise<void> {
  loading.value = true;
  try {
    const list = await attendanceApi.listOvertimePolicies();
    rows.value = list.map((policy) => ({
      groupId: policy.groupId,
      groupName: policy.groupName,
      deptName: policy.deptName ?? null,
      convertMode: policy.convertMode || 'MANUAL',
      ratioWeekday: policy.ratioWeekday ?? 1,
      ratioWeekend: policy.ratioWeekend ?? 1,
      ratioHoliday: policy.ratioHoliday ?? 1,
    }));
  } finally {
    loading.value = false;
  }
}

async function handleSave(row: OvertimePolicyRow): Promise<void> {
  const payload = {
    convertMode: row.convertMode,
    ratioWeekday: Number(row.ratioWeekday) || 0,
    ratioWeekend: Number(row.ratioWeekend) || 0,
    ratioHoliday: Number(row.ratioHoliday) || 0,
  };
  if (payload.ratioWeekday < 0 || payload.ratioWeekend < 0 || payload.ratioHoliday < 0) {
    ElMessage.warning(t('attendance.overtimePolicies.ratioNegative'));
    return;
  }
  savingGroupId.value = row.groupId;
  try {
    await attendanceApi.updateOvertimePolicy(row.groupId, payload);
    ElMessage.success(t('attendance.overtimePolicies.saved', { name: row.groupName }));
  } finally {
    savingGroupId.value = null;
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
          <SlidersHorizontal class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">
            {{ t('attendance.overtimePolicies.title') }}
          </h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.overtimePolicies.subtitle') }}
        </p>
      </div>
      <el-button :loading="loading" @click="load">
        <RefreshCw class="w-4 h-4 mr-1.5" />
        {{ t('common.refresh') }}
      </el-button>
    </section>

    <section class="bf-card p-5 space-y-4">
      <el-table v-loading="loading" :data="rows" row-key="groupId" class="w-full">
        <el-table-column prop="groupName" :label="t('attendance.overtimePolicies.group')" min-width="160" />
        <el-table-column :label="t('attendance.overtimePolicies.department')" width="150">
          <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimePolicies.convertMode')" width="200">
          <template #default="{ row }">
            <el-select v-model="row.convertMode" :disabled="!canWrite" class="w-full">
              <el-option
                v-for="option in convertModeOptions"
                :key="option.value"
                :value="option.value"
                :label="option.label"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimePolicies.ratioWeekday')" width="150">
          <template #default="{ row }">
            <el-input-number
              v-model="row.ratioWeekday"
              :min="0"
              :step="0.1"
              :precision="2"
              :disabled="!canWrite"
              class="w-full"
            />
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimePolicies.ratioWeekend')" width="150">
          <template #default="{ row }">
            <el-input-number
              v-model="row.ratioWeekend"
              :min="0"
              :step="0.1"
              :precision="2"
              :disabled="!canWrite"
              class="w-full"
            />
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.overtimePolicies.ratioHoliday')" width="150">
          <template #default="{ row }">
            <el-input-number
              v-model="row.ratioHoliday"
              :min="0"
              :step="0.1"
              :precision="2"
              :disabled="!canWrite"
              class="w-full"
            />
          </template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="110" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:overtime-policy:write']"
              type="primary"
              size="small"
              :loading="savingGroupId === row.groupId"
              @click="handleSave(row as any)"
            >
              {{ t('common.save') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="!rows.length && !loading" class="space-y-2">
        <p class="text-sm" style="color: var(--bf-text-muted);">
          {{ t('attendance.overtimePolicies.empty') }}
        </p>
        <router-link to="/attendance/groups" class="text-sm" style="color: var(--bf-accent);">
          {{ t('attendance.overtimePolicies.goToGroups') }}
        </router-link>
      </div>
    </section>
  </div>
</template>
