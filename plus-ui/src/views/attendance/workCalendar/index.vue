<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { CalendarDays, Pencil, Plus, Trash2 } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { WorkCalendarDay } from '@/api/attendance/types';

defineOptions({ name: 'WorkCalendarView' });

const { t } = useI18n();

// 原系统默认打开下一年（录入下一年安排的场景）；保留该口径
const year = ref(new Date().getFullYear() + 1);
const rows = ref<WorkCalendarDay[]>([]);
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);

const form = reactive<{
  id: number | null;
  calDate: string;
  dayType: string;
  name: string;
  statutory: boolean;
}>({ id: null, calDate: '', dayType: 'COMPANY_HOLIDAY', name: '', statutory: false });

const weekNames = computed(() => t('attendance.calendar.weekNames').split(','));
function weekday(date: string): string {
  return weekNames.value[new Date(`${date}T00:00:00`).getDay()] ?? '';
}

const typeLabel = computed<Record<string, string>>(() => ({
  HOLIDAY: t('attendance.calendar.typeHoliday'),
  ADJUSTED_WORKDAY: t('attendance.calendar.typeAdjusted'),
  COMPANY_HOLIDAY: t('attendance.calendar.typeCompany'),
}));
const typeTag: Record<string, 'danger' | 'warning' | 'info'> = {
  HOLIDAY: 'danger',
  ADJUSTED_WORKDAY: 'warning',
  COMPANY_HOLIDAY: 'info',
};

async function load(): Promise<void> {
  loading.value = true;
  try {
    rows.value = await attendanceApi.listWorkCalendarYear(year.value);
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  form.id = null;
  form.calDate = '';
  form.dayType = 'COMPANY_HOLIDAY';
  form.name = '';
  form.statutory = false;
  dialogVisible.value = true;
}

function openEdit(row: WorkCalendarDay): void {
  form.id = row.id;
  form.calDate = row.calDate;
  form.dayType = row.dayType;
  form.name = row.name;
  form.statutory = row.statutory;
  dialogVisible.value = true;
}

async function handleSave(): Promise<void> {
  if (!form.calDate) {
    ElMessage.warning(t('attendance.calendar.dateRequired'));
    return;
  }
  if (!form.name.trim()) {
    ElMessage.warning(t('attendance.calendar.nameRequired'));
    return;
  }
  saving.value = true;
  try {
    const payload = {
      id: form.id,
      calDate: form.calDate,
      dayType: form.dayType,
      name: form.name.trim(),
      statutory: form.dayType === 'HOLIDAY' ? form.statutory : false,
    };
    if (form.id !== null) {
      await attendanceApi.updateWorkCalendarDay(form.id, payload);
      ElMessage.success(t('common.updateSuccess'));
    } else {
      await attendanceApi.createWorkCalendarDay(payload);
      ElMessage.success(t('common.createSuccess'));
    }
    dialogVisible.value = false;
    year.value = Number(form.calDate.slice(0, 4));
    await load();
  } finally {
    saving.value = false;
  }
}

async function handleDelete(row: WorkCalendarDay): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t('attendance.calendar.deleteConfirm', { date: row.calDate, name: row.name }),
      t('attendance.calendar.deleteTitle'),
      {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  await attendanceApi.deleteWorkCalendarDay(row.id);
  ElMessage.success(t('common.deleteSuccess'));
  await load();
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
          <CalendarDays class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.calendar.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.calendar.subtitle') }}
        </p>
      </div>
      <el-button v-has-permi="['attendance:calendar:write']" type="primary" @click="openCreate">
        <Plus class="w-4 h-4 mr-1.5" />
        {{ t('attendance.calendar.createTitle') }}
      </el-button>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.calendar.year') }}
        </span>
        <el-input-number
          v-model="year"
          :controls="false"
          :min="2000"
          :max="2100"
          class="!w-28"
          @change="load"
        />
        <span class="text-sm" style="color: var(--bf-text-muted);">
          {{ t('attendance.calendar.total', { count: rows.length }) }}
        </span>
      </div>

      <el-table v-loading="loading" :data="rows" row-key="id" class="w-full">
        <el-table-column prop="calDate" :label="t('attendance.calendar.date')" width="140" />
        <el-table-column :label="t('attendance.calendar.weekday')" width="90">
          <template #default="{ row }">{{ weekday(row.calDate) }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.calendar.type')" width="150">
          <template #default="{ row }">
            <el-tag :type="typeTag[row.dayType] ?? 'info'" effect="light">
              {{ typeLabel[row.dayType] ?? row.dayType }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="name" :label="t('attendance.calendar.name')" min-width="180" />
        <el-table-column :label="t('attendance.calendar.statutory')" width="140">
          <template #default="{ row }">
            <el-tag v-if="row.statutory" type="danger" effect="light">
              {{ t('attendance.calendar.statutory') }}
            </el-tag>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="170" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:calendar:write']"
              link
              type="primary"
              size="small"
              @click="openEdit(row as any)"
            >
              <Pencil class="w-3.5 h-3.5 mr-1" />
              {{ t('common.edit') }}
            </el-button>
            <el-button
              v-has-permi="['attendance:calendar:delete']"
              link
              type="danger"
              size="small"
              @click="handleDelete(row as any)"
            >
              <Trash2 class="w-3.5 h-3.5 mr-1" />
              {{ t('common.delete') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!rows.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.calendar.empty', { year }) }}
      </p>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="form.id ? t('attendance.calendar.editTitle') : t('attendance.calendar.createTitle')"
      width="480px"
      destroy-on-close
    >
      <el-form :model="form" label-position="top">
        <el-form-item :label="t('attendance.calendar.date')">
          <el-date-picker
            v-model="form.calDate"
            type="date"
            value-format="YYYY-MM-DD"
            class="w-full"
          />
        </el-form-item>
        <el-form-item :label="t('attendance.calendar.type')">
          <el-select v-model="form.dayType" class="w-full">
            <el-option value="HOLIDAY" :label="t('attendance.calendar.typeHolidayFull')" />
            <el-option value="ADJUSTED_WORKDAY" :label="t('attendance.calendar.typeAdjustedFull')" />
            <el-option value="COMPANY_HOLIDAY" :label="t('attendance.calendar.typeCompany')" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('attendance.calendar.name')">
          <el-input v-model="form.name" :placeholder="t('attendance.calendar.namePlaceholder')" />
        </el-form-item>
        <el-form-item v-if="form.dayType === 'HOLIDAY'" :label="t('attendance.calendar.statutory')">
          <el-switch v-model="form.statutory" />
          <span class="text-xs ml-2" style="color: var(--bf-text-muted);">
            {{ t('attendance.calendar.statutoryHint') }}
          </span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          {{ t('common.save') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
