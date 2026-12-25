<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Clock, Pencil, Plus, Trash2 } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { AttDepartmentOption, AttShift } from '@/api/attendance/types';

defineOptions({ name: 'ShiftsView' });

const { t } = useI18n();

const shifts = ref<AttShift[]>([]);
const departments = ref<AttDepartmentOption[]>([]);
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);

interface SegmentForm {
  startTime: string;
  endTime: string;
}

const form = reactive<{
  id: number | null;
  name: string;
  code: string;
  segments: SegmentForm[];
  restMinutes: number;
  color: string;
  enabled: boolean;
  allDepartments: boolean;
  departmentIds: number[];
  remark: string;
}>({
  id: null,
  name: '',
  code: '',
  segments: [{ startTime: '09:00', endTime: '18:00' }],
  restMinutes: 60,
  color: '#2563eb',
  enabled: true,
  allDepartments: true,
  departmentIds: [],
  remark: '',
});

const deptNameById = computed(() => {
  const map = new Map<number, string>();
  for (const dept of departments.value) map.set(dept.id, dept.deptName);
  return map;
});

function deptText(shift: AttShift): string {
  if (shift.allDepartments) return t('attendance.allDepartments');
  const names = (shift.departmentIds ?? [])
    .map((id) => deptNameById.value.get(id) ?? `#${id}`)
    .join('、');
  return names || '-';
}

function segmentsText(shift: AttShift): string {
  const segs = shift.segments ?? [];
  if (segs.length > 1) {
    return segs.map((seg) => `${seg.startTime.slice(0, 5)}-${seg.endTime.slice(0, 5)}`).join(' / ');
  }
  return `${(shift.startTime ?? '').slice(0, 5)} – ${(shift.endTime ?? '').slice(0, 5)}`;
}

/** 前端预览工时：各段时长之和减休息（与后端 ShiftService 同一算法）。 */
const previewHours = computed(() => {
  const toMin = (time: string): number => {
    const [h, m] = (time || '00:00').split(':').map(Number);
    return (h ?? 0) * 60 + (m ?? 0);
  };
  let minutes = 0;
  for (const seg of form.segments) {
    if (!seg.startTime || !seg.endTime) return 0;
    let diff = toMin(seg.endTime) - toMin(seg.startTime);
    if (diff <= 0) diff += 24 * 60;
    minutes += diff;
  }
  minutes -= Math.max(0, Number(form.restMinutes) || 0);
  return Math.max(0, Math.round((minutes / 60) * 100) / 100);
});
const previewOvernight = computed(() => {
  const last = form.segments[form.segments.length - 1];
  return Boolean(last?.startTime && last?.endTime && last.endTime <= last.startTime);
});
const previewSpan = computed(() => {
  const first = form.segments[0];
  const last = form.segments[form.segments.length - 1];
  return first && last ? `${first.startTime} – ${last.endTime}` : '';
});

function addSegment(): void {
  form.segments.push({ startTime: '13:00', endTime: '18:00' });
}
function removeSegment(index: number): void {
  if (form.segments.length > 1) form.segments.splice(index, 1);
}
function segmentLabel(index: number): string {
  if (form.segments.length === 2) {
    return index === 0 ? t('attendance.shifts.morning') : t('attendance.shifts.afternoon');
  }
  return t('attendance.shifts.segmentLabel', { index: index + 1 });
}

async function load(): Promise<void> {
  loading.value = true;
  try {
    const [shiftRes, deptRes] = await Promise.allSettled([
      attendanceApi.listShifts(),
      attendanceApi.listDepartmentOptions(),
    ]);
    if (shiftRes.status === 'fulfilled') shifts.value = shiftRes.value;
    if (deptRes.status === 'fulfilled') departments.value = deptRes.value;
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  Object.assign(form, {
    id: null,
    name: '',
    code: '',
    segments: [{ startTime: '09:00', endTime: '18:00' }],
    restMinutes: 60,
    color: '#2563eb',
    enabled: true,
    allDepartments: true,
    departmentIds: [],
    remark: '',
  });
  dialogVisible.value = true;
}

function openEdit(shift: AttShift): void {
  const segs = shift.segments?.length
    ? shift.segments.map((seg) => ({
        startTime: seg.startTime.slice(0, 5),
        endTime: seg.endTime.slice(0, 5),
      }))
    : [
        {
          startTime: (shift.startTime ?? '09:00').slice(0, 5),
          endTime: (shift.endTime ?? '18:00').slice(0, 5),
        },
      ];
  Object.assign(form, {
    id: shift.id,
    name: shift.name,
    code: shift.code,
    segments: segs,
    restMinutes: shift.restMinutes ?? 0,
    color: shift.color ?? '#2563eb',
    enabled: shift.enabled !== false,
    allDepartments: shift.allDepartments !== false,
    departmentIds: [...(shift.departmentIds ?? [])],
    remark: shift.remark ?? '',
  });
  dialogVisible.value = true;
}

async function handleSave(): Promise<void> {
  if (!form.name.trim()) {
    ElMessage.warning(t('attendance.shifts.nameRequired'));
    return;
  }
  if (!form.code.trim()) {
    ElMessage.warning(t('attendance.shifts.codeRequired'));
    return;
  }
  const segs = form.segments.filter((seg) => seg.startTime && seg.endTime);
  if (!segs.length) {
    ElMessage.warning(t('attendance.shifts.segmentRequired'));
    return;
  }
  if (!form.allDepartments && !form.departmentIds.length) {
    ElMessage.warning(t('attendance.shifts.deptRequired'));
    return;
  }
  saving.value = true;
  try {
    const payload = {
      id: form.id,
      name: form.name.trim(),
      code: form.code.trim(),
      startTime: segs[0]?.startTime,
      endTime: segs[segs.length - 1]?.endTime,
      restMinutes: Number(form.restMinutes) || 0,
      color: form.color,
      enabled: form.enabled,
      allDepartments: form.allDepartments,
      departmentIds: form.allDepartments ? [] : form.departmentIds,
      segments: segs,
      remark: form.remark.trim() || null,
    };
    if (form.id !== null) {
      await attendanceApi.updateShift(form.id, payload);
      ElMessage.success(t('common.updateSuccess'));
    } else {
      await attendanceApi.createShift(payload);
      ElMessage.success(t('common.createSuccess'));
    }
    dialogVisible.value = false;
    await load();
  } finally {
    saving.value = false;
  }
}

async function handleToggleEnabled(shift: AttShift): Promise<void> {
  await attendanceApi.updateShift(shift.id, {
    id: shift.id,
    name: shift.name,
    code: shift.code,
    startTime: shift.startTime,
    endTime: shift.endTime,
    restMinutes: shift.restMinutes,
    color: shift.color,
    enabled: !shift.enabled,
    allDepartments: shift.allDepartments,
    departmentIds: shift.departmentIds ?? [],
    segments: (shift.segments ?? []).map((seg) => ({
      startTime: seg.startTime.slice(0, 5),
      endTime: seg.endTime.slice(0, 5),
    })),
    remark: shift.remark,
  });
  ElMessage.success(t('common.operationSuccess'));
  await load();
}

async function handleDelete(shift: AttShift): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t('attendance.shifts.deleteConfirm', { name: shift.name }),
      t('attendance.shifts.deleteTitle'),
      {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  await attendanceApi.deleteShift(shift.id);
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
          <Clock class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.shifts.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.shifts.subtitle') }}
        </p>
      </div>
      <el-button v-has-permi="['attendance:shift:write']" type="primary" @click="openCreate">
        <Plus class="w-4 h-4 mr-1.5" />
        {{ t('attendance.shifts.createTitle') }}
      </el-button>
    </section>

    <section class="bf-card p-5 space-y-4">
      <el-table v-loading="loading" :data="shifts" row-key="id" class="w-full">
        <el-table-column :label="t('attendance.shifts.name')" min-width="150">
          <template #default="{ row }">
            <span
              class="inline-block w-3 h-3 rounded mr-1.5 align-middle"
              :style="{ background: row.color || '#2563eb' }"
            />
            {{ row.name }}
          </template>
        </el-table-column>
        <el-table-column prop="code" :label="t('attendance.shifts.code')" width="110" />
        <el-table-column :label="t('attendance.shifts.span')" min-width="220">
          <template #default="{ row }">
            {{ segmentsText(row as any) }}
            <el-tag v-if="row.overnight" type="danger" size="small" effect="light" class="ml-1">
              {{ t('attendance.shifts.overnight') }}
            </el-tag>
            <el-tag
              v-if="(row.segments?.length ?? 0) > 1"
              type="warning"
              size="small"
              effect="light"
              class="ml-1"
            >
              {{ t('attendance.shifts.segmentsCount', { count: row.segments.length }) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.shifts.workHours')" width="120">
          <template #default="{ row }">{{ row.workHours }} {{ t('attendance.hoursUnit') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.shifts.restMinutes')" width="150">
          <template #default="{ row }">
            {{ row.restMinutes }} {{ t('attendance.minutesUnit') }}
          </template>
        </el-table-column>
        <el-table-column :label="t('common.status')" width="100">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'" effect="light">
              {{ row.enabled ? t('common.active') : t('common.disabled') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.shifts.applicableDepts')" min-width="160">
          <template #default="{ row }">{{ deptText(row as any) }}</template>
        </el-table-column>
        <el-table-column prop="remark" :label="t('common.remark')" min-width="120" show-overflow-tooltip />
        <el-table-column :label="t('common.actions')" width="230" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:shift:write']"
              link
              type="primary"
              size="small"
              @click="openEdit(row as any)"
            >
              <Pencil class="w-3.5 h-3.5 mr-1" />
              {{ t('common.edit') }}
            </el-button>
            <el-button
              v-has-permi="['attendance:shift:write']"
              link
              size="small"
              @click="handleToggleEnabled(row as any)"
            >
              {{ row.enabled ? t('attendance.shifts.disableAction') : t('attendance.shifts.enableAction') }}
            </el-button>
            <el-button
              v-has-permi="['attendance:shift:write']"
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

      <p v-if="!shifts.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.shifts.empty') }}
      </p>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="form.id ? t('attendance.shifts.editTitle') : t('attendance.shifts.createTitle')"
      width="600px"
      destroy-on-close
    >
      <el-form :model="form" label-position="top">
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-x-4">
          <el-form-item :label="t('attendance.shifts.name')">
            <el-input v-model="form.name" :placeholder="t('attendance.shifts.namePlaceholder')" />
          </el-form-item>
          <el-form-item :label="t('attendance.shifts.code')">
            <el-input v-model="form.code" :placeholder="t('attendance.shifts.codePlaceholder')" />
          </el-form-item>
        </div>
        <el-form-item :label="t('attendance.shifts.applicableDepts')">
          <div class="w-full">
            <el-checkbox v-model="form.allDepartments">
              {{ t('attendance.allDepartments') }}
            </el-checkbox>
            <el-select
              v-model="form.departmentIds"
              multiple
              :placeholder="t('attendance.shifts.selectDepts')"
              :disabled="form.allDepartments"
              class="w-full mt-1.5"
            >
              <el-option
                v-for="dept in departments"
                :key="dept.id"
                :label="dept.deptName"
                :value="dept.id"
              />
            </el-select>
            <div class="text-[11px] mt-1" style="color: var(--bf-text-muted);">
              {{ t('attendance.shifts.applicableHint') }}
            </div>
          </div>
        </el-form-item>
        <div class="grid grid-cols-1 sm:grid-cols-3 gap-x-4">
          <el-form-item :label="t('attendance.shifts.restMinutes')">
            <el-input-number v-model="form.restMinutes" :min="0" class="w-full" />
          </el-form-item>
          <el-form-item :label="t('attendance.shifts.color')">
            <el-color-picker v-model="form.color" />
          </el-form-item>
          <el-form-item :label="t('attendance.shifts.enabled')">
            <el-switch v-model="form.enabled" />
          </el-form-item>
        </div>
        <el-form-item :label="t('common.remark')">
          <el-input v-model="form.remark" />
        </el-form-item>
        <el-form-item :label="t('attendance.shifts.segments')">
          <div
            class="w-full rounded-lg border px-3 py-2.5"
            style="border-color: var(--bf-border-subtle);"
          >
            <div class="flex items-center justify-between mb-2">
              <span class="text-sm font-medium">{{ t('attendance.shifts.segmentsHint') }}</span>
              <el-button size="small" @click="addSegment">
                <Plus class="w-3.5 h-3.5 mr-1" />
                {{ t('attendance.shifts.addSegment') }}
              </el-button>
            </div>
            <div
              v-for="(seg, index) in form.segments"
              :key="index"
              class="flex items-center gap-2 my-1.5"
            >
              <span class="min-w-14 text-sm">{{ segmentLabel(index) }}</span>
              <el-time-picker
                v-model="seg.startTime"
                value-format="HH:mm"
                format="HH:mm"
                :placeholder="t('attendance.shifts.startTime')"
                class="!w-32"
              />
              <span>-</span>
              <el-time-picker
                v-model="seg.endTime"
                value-format="HH:mm"
                format="HH:mm"
                :placeholder="t('attendance.shifts.endTime')"
                class="!w-32"
              />
              <el-button
                v-if="form.segments.length > 1"
                size="small"
                type="danger"
                plain
                @click="removeSegment(index)"
              >
                {{ t('common.delete') }}
              </el-button>
            </div>
          </div>
        </el-form-item>
        <p class="text-sm" style="color: var(--bf-text-secondary);">
          {{
            t('attendance.shifts.preview', {
              span: previewSpan,
              hours: previewHours,
              rest: form.restMinutes,
            })
          }}
          <span v-if="previewOvernight" class="text-red-500">
            {{ t('attendance.shifts.previewOvernight') }}
          </span>
        </p>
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
