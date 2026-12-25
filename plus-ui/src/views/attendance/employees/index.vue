<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { Pencil, Plus, Search, Users } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { AttDepartmentOption, AttEmployee, AttGroupOption } from '@/api/attendance/types';

defineOptions({ name: 'EmployeesView' });

const { t } = useI18n();

const loading = ref(false);
const saving = ref(false);
const employees = ref<AttEmployee[]>([]);
const departments = ref<AttDepartmentOption[]>([]);
const groupOptions = ref<AttGroupOption[]>([]);

const query = reactive({ keyword: '', departmentId: undefined as number | undefined });

interface DeptTreeNode {
  id: number;
  deptName: string;
  children: DeptTreeNode[];
}

/** 后端部门选项是扁平表（id/parentId），前端拼树供 el-tree-select 用。 */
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

const filteredEmployees = computed(() => {
  const keyword = query.keyword.trim().toLowerCase();
  const deptIds = query.departmentId !== undefined ? deptSubtreeIds(query.departmentId) : null;
  return employees.value.filter((emp) => {
    if (deptIds && (emp.deptId === null || !deptIds.has(emp.deptId))) return false;
    if (!keyword) return true;
    return [emp.name, emp.dingtalkUserid, emp.mobile]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(keyword));
  });
});

const dialogVisible = ref(false);
const editingId = ref<number | null>(null);
const formRef = ref<FormInstance>();
const form = reactive<{
  name: string;
  deptId: number | null;
  groupId: number | null;
  dingtalkUserid: string;
  dingtalkUnionid: string;
  mobile: string;
  hireDate: string | null;
  iamUserId: number | null;
  sortOrder: number | null;
  status: string;
}>({
  name: '',
  deptId: null,
  groupId: null,
  dingtalkUserid: '',
  dingtalkUnionid: '',
  mobile: '',
  hireDate: null,
  iamUserId: null,
  sortOrder: null,
  status: 'ACTIVE',
});

const rules = computed<FormRules>(() => ({
  name: [{ required: true, message: t('attendance.employees.nameRequired'), trigger: 'blur' }],
}));

async function load(): Promise<void> {
  loading.value = true;
  try {
    const [emps, depts, groups] = await Promise.allSettled([
      attendanceApi.listEmployees(),
      attendanceApi.listDepartmentOptions(),
      attendanceApi.listGroupOptions(),
    ]);
    if (emps.status === 'fulfilled') employees.value = emps.value;
    if (depts.status === 'fulfilled') departments.value = depts.value;
    if (groups.status === 'fulfilled') groupOptions.value = groups.value;
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  editingId.value = null;
  Object.assign(form, {
    name: '',
    deptId: null,
    groupId: null,
    dingtalkUserid: '',
    dingtalkUnionid: '',
    mobile: '',
    hireDate: null,
    iamUserId: null,
    sortOrder: null,
    status: 'ACTIVE',
  });
  dialogVisible.value = true;
}

function openEdit(row: AttEmployee): void {
  editingId.value = row.id;
  Object.assign(form, {
    name: row.name,
    deptId: row.deptId,
    groupId: row.groupId,
    dingtalkUserid: row.dingtalkUserid ?? '',
    dingtalkUnionid: row.dingtalkUnionid ?? '',
    mobile: row.mobile ?? '',
    hireDate: row.hireDate,
    iamUserId: row.iamUserId,
    sortOrder: row.sortOrder,
    status: row.status ?? 'ACTIVE',
  });
  dialogVisible.value = true;
}

async function handleSave(): Promise<void> {
  if (!formRef.value || saving.value) return;
  const valid = await formRef.value.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    const payload = {
      id: editingId.value,
      name: form.name.trim(),
      deptId: form.deptId,
      groupId: form.groupId,
      dingtalkUserid: form.dingtalkUserid.trim() || null,
      dingtalkUnionid: form.dingtalkUnionid.trim() || null,
      mobile: form.mobile.trim() || null,
      hireDate: form.hireDate,
      iamUserId: form.iamUserId,
      sortOrder: form.sortOrder,
      status: form.status,
    };
    if (editingId.value !== null) {
      await attendanceApi.updateEmployee(editingId.value, payload);
      ElMessage.success(t('common.updateSuccess'));
    } else {
      await attendanceApi.createEmployee(payload);
      ElMessage.success(t('common.createSuccess'));
    }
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
          <Users class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.employees.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.employees.subtitle') }}
        </p>
      </div>
      <el-button v-has-permi="['attendance:employee:write']" type="primary" @click="openCreate">
        <Plus class="w-4 h-4 mr-1.5" />
        {{ t('attendance.employees.createTitle') }}
      </el-button>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <el-input
          v-model="query.keyword"
          :placeholder="t('attendance.employees.searchPlaceholder')"
          clearable
          class="!w-72"
        >
          <template #prefix>
            <Search class="w-4 h-4" style="color: var(--bf-text-muted);" />
          </template>
        </el-input>
        <el-tree-select
          v-model="query.departmentId"
          :data="departmentTree"
          :props="({ value: 'id', label: 'deptName', children: 'children' } as any)"
          check-strictly
          clearable
          :placeholder="t('attendance.employees.department')"
          class="!w-56"
        />
      </div>

      <el-table v-loading="loading" :data="filteredEmployees" row-key="id" class="w-full">
        <el-table-column prop="name" :label="t('attendance.employees.name')" min-width="120" />
        <el-table-column :label="t('attendance.employees.department')" min-width="130">
          <template #default="{ row }">{{ row.deptName || t('attendance.noDept') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.employees.group')" min-width="130">
          <template #default="{ row }">{{ row.groupName || t('attendance.ungrouped') }}</template>
        </el-table-column>
        <el-table-column
          prop="dingtalkUserid"
          :label="t('attendance.employees.dingtalkUserid')"
          min-width="150"
          show-overflow-tooltip
        />
        <el-table-column prop="mobile" :label="t('attendance.employees.mobile')" min-width="130" />
        <el-table-column prop="hireDate" :label="t('attendance.employees.hireDate')" width="120" />
        <el-table-column :label="t('common.status')" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'DISABLED' ? 'info' : 'success'" effect="light">
              {{
                row.status === 'DISABLED'
                  ? t('attendance.employees.statusDisabled')
                  : t('attendance.employees.statusActive')
              }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="110" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:employee:write']"
              link
              type="primary"
              size="small"
              @click="openEdit(row as any)"
            >
              <Pencil class="w-3.5 h-3.5 mr-1" />
              {{ t('common.edit') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!filteredEmployees.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{ t('attendance.employees.empty') }}
      </p>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? t('attendance.employees.editTitle') : t('attendance.employees.createTitle')"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-x-4">
          <el-form-item :label="t('attendance.employees.name')" prop="name">
            <el-input v-model="form.name" />
          </el-form-item>
          <el-form-item :label="t('attendance.employees.department')">
            <el-tree-select
              v-model="form.deptId"
              :data="departmentTree"
              :props="({ value: 'id', label: 'deptName', children: 'children' } as any)"
              check-strictly
              clearable
              class="w-full"
            />
          </el-form-item>
          <el-form-item :label="t('attendance.employees.group')">
            <el-select v-model="form.groupId" clearable class="w-full">
              <el-option
                v-for="group in groupOptions.filter((g) => g.groupId !== null)"
                :key="group.groupId as number"
                :label="group.name"
                :value="group.groupId as number"
              />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('common.status')">
            <el-select v-model="form.status" class="w-full">
              <el-option value="ACTIVE" :label="t('attendance.employees.statusActive')" />
              <el-option value="DISABLED" :label="t('attendance.employees.statusDisabled')" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('attendance.employees.dingtalkUserid')">
            <el-input v-model="form.dingtalkUserid" />
          </el-form-item>
          <el-form-item :label="t('attendance.employees.dingtalkUnionid')">
            <el-input v-model="form.dingtalkUnionid" />
          </el-form-item>
          <el-form-item :label="t('attendance.employees.mobile')">
            <el-input v-model="form.mobile" />
          </el-form-item>
          <el-form-item :label="t('attendance.employees.hireDate')">
            <el-date-picker
              v-model="form.hireDate"
              type="date"
              value-format="YYYY-MM-DD"
              clearable
              class="w-full"
            />
          </el-form-item>
          <el-form-item :label="t('attendance.employees.iamUserId')">
            <el-input-number v-model="form.iamUserId" :controls="false" class="w-full" />
            <div class="text-[11px] mt-1" style="color: var(--bf-text-muted);">
              {{ t('attendance.employees.iamUserIdHint') }}
            </div>
          </el-form-item>
          <el-form-item :label="t('attendance.employees.sortOrder')">
            <el-input-number v-model="form.sortOrder" :controls="false" class="w-full" />
          </el-form-item>
        </div>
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
