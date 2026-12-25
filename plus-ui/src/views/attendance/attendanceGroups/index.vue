<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Pencil, Plus, Trash2, UsersRound } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { AttEmployee, AttGroup } from '@/api/attendance/types';

defineOptions({ name: 'AttendanceGroupsView' });

const { t } = useI18n();

const groups = ref<AttGroup[]>([]);
const employees = ref<AttEmployee[]>([]);
const loading = ref(false);

const groupNameById = computed(() => {
  const map = new Map<number, string>();
  for (const group of groups.value) map.set(group.groupId, group.name);
  return map;
});
const ungroupedCount = computed(
  () => employees.value.filter((e) => !e.groupId || !groupNameById.value.has(e.groupId)).length,
);

const modeLabel = computed<Record<string, string>>(() => ({
  AUTO_COMP_OFF: t('attendance.groups.modeAutoCompOff'),
  AUTO_WORK_HOURS: t('attendance.groups.modeAutoWorkHours'),
  MANUAL: t('attendance.groups.modeManual'),
}));

async function load(): Promise<void> {
  loading.value = true;
  try {
    const [groupRes, empRes] = await Promise.allSettled([
      attendanceApi.listGroups(),
      attendanceApi.listEmployees(),
    ]);
    if (groupRes.status === 'fulfilled') groups.value = groupRes.value;
    if (empRes.status === 'fulfilled') employees.value = empRes.value;
  } finally {
    loading.value = false;
  }
}

// 新建 / 编辑：成员挑人（部门筛选 + 姓名搜索 + 全选当前筛选）
const dialogVisible = ref(false);
const saving = ref(false);
const editing = ref<AttGroup | null>(null);
const formName = ref('');
const selectedIds = ref<number[]>([]);
const deptFilter = ref<number | undefined>(undefined);
const keyword = ref('');

const departmentOptions = computed(() => {
  const map = new Map<number, string>();
  for (const emp of employees.value) {
    if (emp.deptId !== null && emp.deptName) map.set(emp.deptId, emp.deptName);
  }
  return [...map.entries()].map(([id, name]) => ({ id, name }));
});
const filteredEmployees = computed(() =>
  employees.value.filter(
    (emp) =>
      (deptFilter.value === undefined || emp.deptId === deptFilter.value) &&
      (!keyword.value.trim() || emp.name.includes(keyword.value.trim())),
  ),
);

function openCreate(): void {
  editing.value = null;
  formName.value = '';
  selectedIds.value = [];
  deptFilter.value = undefined;
  keyword.value = '';
  dialogVisible.value = true;
}

function openEdit(row: AttGroup): void {
  editing.value = row;
  formName.value = row.name;
  selectedIds.value = row.members.map((member) => member.id);
  deptFilter.value = undefined;
  keyword.value = '';
  dialogVisible.value = true;
}

function selectFiltered(): void {
  const set = new Set(selectedIds.value);
  for (const emp of filteredEmployees.value) set.add(emp.id);
  selectedIds.value = [...set];
}

function currentGroupLabel(emp: AttEmployee): string {
  if (!emp.groupId) return t('attendance.ungrouped');
  if (editing.value && emp.groupId === editing.value.groupId) {
    return t('attendance.groups.thisGroup');
  }
  return t('attendance.groups.currentGroup', {
    name: groupNameById.value.get(emp.groupId) ?? String(emp.groupId),
  });
}

async function handleSave(): Promise<void> {
  if (!formName.value.trim()) {
    ElMessage.warning(t('attendance.groups.nameRequired'));
    return;
  }
  saving.value = true;
  try {
    const payload = { name: formName.value.trim(), memberIds: selectedIds.value };
    if (editing.value) {
      await attendanceApi.updateGroup(editing.value.groupId, payload);
      ElMessage.success(
        t('attendance.groups.saved', { name: payload.name, count: selectedIds.value.length }),
      );
    } else {
      await attendanceApi.createGroup(payload);
      ElMessage.success(
        t('attendance.groups.created', { name: payload.name, count: selectedIds.value.length }),
      );
    }
    dialogVisible.value = false;
    await load();
  } finally {
    saving.value = false;
  }
}

async function handleDelete(row: AttGroup): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t('attendance.groups.deleteConfirm', { name: row.name, count: row.memberCount }),
      t('attendance.groups.deleteTitle'),
      {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  await attendanceApi.deleteGroup(row.groupId);
  ElMessage.success(t('attendance.groups.deleted', { name: row.name }));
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
          <UsersRound class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.groups.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.groups.subtitle') }}
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-3">
        <span class="text-sm" style="color: var(--bf-text-muted);">
          {{ t('attendance.groups.summary', { count: groups.length, ungrouped: ungroupedCount }) }}
        </span>
        <el-button v-has-permi="['attendance:group:write']" type="primary" @click="openCreate">
          <Plus class="w-4 h-4 mr-1.5" />
          {{ t('attendance.groups.createTitle') }}
        </el-button>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <el-table v-loading="loading" :data="groups" row-key="groupId" class="w-full">
        <el-table-column prop="name" :label="t('attendance.groups.name')" min-width="160" />
        <el-table-column prop="memberCount" :label="t('attendance.groups.memberCount')" width="100" />
        <el-table-column :label="t('attendance.groups.members')" min-width="280">
          <template #default="{ row }">
            <span v-if="row.members.length">
              {{ row.members.map((member: { name: string }) => member.name).join('、') }}
            </span>
            <span v-else style="color: var(--bf-text-muted);">
              {{ t('attendance.groups.noMembers') }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.groups.convertMode')" width="140">
          <template #default="{ row }">
            {{ row.convertMode ? (modeLabel[row.convertMode] ?? row.convertMode) : '-' }}
          </template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="170" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:group:write']"
              link
              type="primary"
              size="small"
              @click="openEdit(row as any)"
            >
              <Pencil class="w-3.5 h-3.5 mr-1" />
              {{ t('common.edit') }}
            </el-button>
            <el-button
              v-has-permi="['attendance:group:delete']"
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

      <p v-if="!groups.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.groups.empty') }}
      </p>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="editing ? t('attendance.groups.editTitle') : t('attendance.groups.createTitle')"
      width="640px"
      destroy-on-close
    >
      <el-form label-position="top">
        <el-form-item :label="t('attendance.groups.name')">
          <el-input
            v-model="formName"
            :placeholder="t('attendance.groups.namePlaceholder')"
            maxlength="128"
          />
        </el-form-item>
        <el-form-item :label="t('attendance.groups.pickMembers')">
          <div class="w-full space-y-3">
            <div class="flex flex-wrap items-center gap-2">
              <el-select
                v-model="deptFilter"
                clearable
                :placeholder="t('attendance.groups.allDeptFilter')"
                class="!w-44"
              >
                <el-option
                  v-for="dept in departmentOptions"
                  :key="dept.id"
                  :value="dept.id"
                  :label="dept.name"
                />
              </el-select>
              <el-input
                v-model="keyword"
                clearable
                :placeholder="t('attendance.groups.searchName')"
                class="!w-40"
              />
              <el-button size="small" @click="selectFiltered">
                {{ t('attendance.groups.selectFiltered') }}
              </el-button>
              <el-button size="small" @click="selectedIds = []">{{ t('common.clearAll') }}</el-button>
              <span class="text-sm" style="color: var(--bf-text-muted);">
                {{ t('attendance.groups.selectedCount', { count: selectedIds.length }) }}
              </span>
            </div>
            <div
              class="max-h-72 overflow-y-auto rounded-lg border px-3 py-2"
              style="border-color: var(--bf-border-subtle);"
            >
              <el-checkbox-group v-model="selectedIds">
                <div
                  v-for="emp in filteredEmployees"
                  :key="emp.id"
                  class="flex items-center gap-2.5 py-1"
                >
                  <el-checkbox :value="emp.id">{{ emp.name }}</el-checkbox>
                  <span class="text-xs" style="color: var(--bf-text-muted);">
                    {{ emp.deptName || t('attendance.noDept') }} · {{ currentGroupLabel(emp) }}
                  </span>
                </div>
              </el-checkbox-group>
              <p
                v-if="!filteredEmployees.length"
                class="text-sm py-2"
                style="color: var(--bf-text-muted);"
              >
                {{ t('attendance.groups.noFiltered') }}
              </p>
            </div>
            <p class="text-xs" style="color: var(--bf-text-muted);">
              {{ t('attendance.groups.pickHint') }}
            </p>
          </div>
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
