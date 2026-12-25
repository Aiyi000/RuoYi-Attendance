<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Pencil, Plus, RefreshCw, Trash2, Umbrella } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { LeaveType, SaveLeaveTypePayload } from '@/api/attendance/types';

defineOptions({ name: 'LeaveTypeView' });

const { t } = useI18n();

const rows = ref<LeaveType[]>([]);
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const togglingId = ref<number | null>(null);

// 流程编码可选值：留空回落 leave-approval（后端 ApprovalService 口径），也可手填自定义编码
const flowCodeOptions = computed(() => [
  { value: '', label: t('attendance.leaveTypes.flowDefault') },
  { value: 'leave-approval', label: t('attendance.leaveTypes.flowLeave') },
  { value: 'marriage-approval', label: t('attendance.leaveTypes.flowMarriage') },
]);

interface LeaveTypeForm {
  id: number | null;
  code: string;
  name: string;
  enabled: boolean;
  sortOrder: number;
  needBalance: boolean;
  annualQuotaHours: number | null;
  accrualRule: string;
  flowCode: string;
  needAttachment: boolean;
  expireRuleText: string;
}

const form = reactive<LeaveTypeForm>({
  id: null,
  code: '',
  name: '',
  enabled: true,
  sortOrder: 0,
  needBalance: false,
  annualQuotaHours: null,
  accrualRule: '',
  flowCode: '',
  needAttachment: false,
  expireRuleText: '',
});
const isEdit = computed(() => form.id !== null);

async function load(): Promise<void> {
  loading.value = true;
  try {
    rows.value = await attendanceApi.listLeaveTypes();
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  Object.assign(form, {
    id: null,
    code: '',
    name: '',
    enabled: true,
    sortOrder: 0,
    needBalance: false,
    annualQuotaHours: null,
    accrualRule: '',
    flowCode: '',
    needAttachment: false,
    expireRuleText: '',
  });
  dialogVisible.value = true;
}

function openEdit(row: LeaveType): void {
  Object.assign(form, {
    id: row.id,
    code: row.code,
    name: row.name,
    enabled: row.enabled !== false,
    sortOrder: row.sortOrder ?? 0,
    needBalance: !!row.needBalance,
    annualQuotaHours: row.annualQuotaHours ?? null,
    accrualRule: row.accrualRule ?? '',
    flowCode: row.flowCode ?? '',
    needAttachment: !!row.needAttachment,
    expireRuleText: row.expireRule ?? '',
  });
  dialogVisible.value = true;
}

/** expireRule 后端为 JSON 字符串（如 {"months":12,"notifyBeforeDays":7}），留空=无有效期。 */
function parseExpireRule(): string | null {
  const text = form.expireRuleText.trim();
  if (!text) return null;
  JSON.parse(text); // 仅校验合法性，原文透传
  return text;
}

async function handleSave(): Promise<void> {
  if (!form.name.trim()) {
    ElMessage.warning(t('attendance.leaveTypes.nameRequired'));
    return;
  }
  if (!isEdit.value) {
    if (!form.code.trim()) {
      ElMessage.warning(t('attendance.leaveTypes.codeRequired'));
      return;
    }
    if (!/^[A-Z0-9_]+$/.test(form.code.trim())) {
      ElMessage.warning(t('attendance.leaveTypes.codePattern'));
      return;
    }
  }
  let expireRule: string | null;
  try {
    expireRule = parseExpireRule();
  } catch {
    ElMessage.warning(t('attendance.leaveTypes.expireRuleInvalid'));
    return;
  }
  const payload: SaveLeaveTypePayload = {
    code: form.code.trim(),
    name: form.name.trim(),
    enabled: form.enabled,
    sortOrder: Number(form.sortOrder) || 0,
    needBalance: form.needBalance,
    // 定额清空（undefined/null/空串）= 不限额，显式传 null，后端才能清掉旧值
    annualQuotaHours:
      form.annualQuotaHours === null || form.annualQuotaHours === undefined
        ? null
        : Number(form.annualQuotaHours),
    accrualRule: form.accrualRule.trim() || null,
    flowCode: form.flowCode.trim() || null,
    needAttachment: form.needAttachment,
    expireRule,
  };
  saving.value = true;
  try {
    if (form.id !== null) {
      await attendanceApi.updateLeaveType(form.id, payload);
      ElMessage.success(t('common.updateSuccess'));
    } else {
      await attendanceApi.createLeaveType(payload);
      ElMessage.success(t('common.createSuccess'));
    }
    dialogVisible.value = false;
    await load();
  } finally {
    saving.value = false;
  }
}

/** 行内启停：全量回写该行字段，只翻 enabled。 */
async function handleToggle(row: LeaveType): Promise<void> {
  togglingId.value = row.id;
  try {
    await attendanceApi.updateLeaveType(row.id, {
      code: row.code,
      name: row.name,
      enabled: row.enabled === false,
      sortOrder: row.sortOrder ?? 0,
      needBalance: !!row.needBalance,
      annualQuotaHours: row.annualQuotaHours ?? null,
      accrualRule: row.accrualRule ?? null,
      flowCode: row.flowCode ?? null,
      needAttachment: !!row.needAttachment,
      expireRule: row.expireRule ?? null,
    });
    ElMessage.success(t('common.operationSuccess'));
    await load();
  } finally {
    togglingId.value = null;
  }
}

async function handleDelete(row: LeaveType): Promise<void> {
  try {
    await ElMessageBox.confirm(
      t('attendance.leaveTypes.deleteConfirm', { name: row.name, code: row.code }),
      t('attendance.leaveTypes.deleteTitle'),
      {
        type: 'warning',
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    );
  } catch {
    return;
  }
  // 已有申请/余额引用时后端拦截，错误由 http 层统一提示
  await attendanceApi.deleteLeaveType(row.id);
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
          <Umbrella class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">{{ t('attendance.leaveTypes.title') }}</h1>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.leaveTypes.subtitle') }}
        </p>
      </div>
      <div class="flex items-center gap-2">
        <el-button :loading="loading" @click="load">
          <RefreshCw class="w-4 h-4 mr-1.5" />
          {{ t('common.refresh') }}
        </el-button>
        <el-button v-has-permi="['attendance:leave-type:write']" type="primary" @click="openCreate">
          <Plus class="w-4 h-4 mr-1.5" />
          {{ t('attendance.leaveTypes.createTitle') }}
        </el-button>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <el-table v-loading="loading" :data="rows" row-key="id" class="w-full">
        <el-table-column prop="code" :label="t('attendance.leaveTypes.code')" width="140" />
        <el-table-column prop="name" :label="t('attendance.leaveTypes.name')" width="120" />
        <el-table-column :label="t('attendance.leaveTypes.enabled')" width="90">
          <template #default="{ row }">
            <el-tag :type="row.enabled === false ? 'info' : 'success'" effect="light">
              {{ row.enabled === false ? t('common.disabled') : t('common.active') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sortOrder" :label="t('common.sortOrder')" width="80" />
        <el-table-column :label="t('attendance.leaveTypes.needBalance')" width="100">
          <template #default="{ row }">{{ row.needBalance ? t('common.yes') : t('common.no') }}</template>
        </el-table-column>
        <el-table-column :label="t('attendance.leaveTypes.annualQuotaHours')" width="150">
          <template #default="{ row }">
            <span v-if="row.annualQuotaHours !== null && row.annualQuotaHours !== undefined">
              {{ row.annualQuotaHours }} {{ t('attendance.hoursUnit') }}
            </span>
            <span v-else style="color: var(--bf-text-muted);">
              {{ t('attendance.leaveTypes.unlimited') }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.leaveTypes.accrualRule')" min-width="140">
          <template #default="{ row }">
            <span v-if="row.accrualRule">{{ row.accrualRule }}</span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.leaveTypes.flowCode')" width="180">
          <template #default="{ row }">
            <span v-if="row.flowCode">{{ row.flowCode }}</span>
            <span v-else style="color: var(--bf-text-muted);">
              {{ t('attendance.leaveTypes.flowDefaultShort') }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.leaveTypes.needAttachment')" width="90">
          <template #default="{ row }">
            {{ row.needAttachment ? t('common.yes') : t('common.no') }}
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.leaveTypes.expireRule')" min-width="180">
          <template #default="{ row }">
            <span v-if="row.expireRule" class="break-all">{{ row.expireRule }}</span>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="230" fixed="right">
          <template #default="{ row }">
            <el-button
              v-has-permi="['attendance:leave-type:write']"
              link
              type="primary"
              size="small"
              @click="openEdit(row as any)"
            >
              <Pencil class="w-3.5 h-3.5 mr-1" />
              {{ t('common.edit') }}
            </el-button>
            <el-button
              v-has-permi="['attendance:leave-type:write']"
              link
              :type="row.enabled === false ? 'success' : 'warning'"
              size="small"
              :loading="togglingId === row.id"
              @click="handleToggle(row as any)"
            >
              {{ row.enabled === false ? t('common.active') : t('common.disabled') }}
            </el-button>
            <el-button
              v-has-permi="['attendance:leave-type:delete']"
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
        {{ t('attendance.leaveTypes.empty') }}
      </p>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? t('attendance.leaveTypes.editTitle') : t('attendance.leaveTypes.createTitle')"
      width="560px"
      destroy-on-close
    >
      <el-form :model="form" label-position="top">
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-x-4">
          <el-form-item :label="t('attendance.leaveTypes.code')">
            <el-input
              v-model="form.code"
              :placeholder="t('attendance.leaveTypes.codePlaceholder')"
              :disabled="isEdit"
            />
            <div class="text-[11px] mt-1" style="color: var(--bf-text-muted);">
              {{ t('attendance.leaveTypes.codeHint') }}
            </div>
          </el-form-item>
          <el-form-item :label="t('attendance.leaveTypes.name')">
            <el-input v-model="form.name" :placeholder="t('attendance.leaveTypes.namePlaceholder')" />
          </el-form-item>
          <el-form-item :label="t('attendance.leaveTypes.enabled')">
            <el-switch v-model="form.enabled" />
          </el-form-item>
          <el-form-item :label="t('common.sortOrder')">
            <el-input-number v-model="form.sortOrder" :min="0" :controls="false" class="w-full" />
          </el-form-item>
          <el-form-item :label="t('attendance.leaveTypes.needBalance')">
            <el-switch v-model="form.needBalance" />
            <span class="text-xs ml-2" style="color: var(--bf-text-muted);">
              {{ t('attendance.leaveTypes.needBalanceHint') }}
            </span>
          </el-form-item>
          <el-form-item :label="t('attendance.leaveTypes.needAttachment')">
            <el-switch v-model="form.needAttachment" />
            <span class="text-xs ml-2" style="color: var(--bf-text-muted);">
              {{ t('attendance.leaveTypes.needAttachmentHint') }}
            </span>
          </el-form-item>
          <el-form-item :label="t('attendance.leaveTypes.annualQuotaHours')">
            <el-input-number
              v-model="form.annualQuotaHours"
              :min="0"
              :step="8"
              :controls="false"
              :placeholder="t('attendance.leaveTypes.quotaPlaceholder')"
              class="w-full"
            />
          </el-form-item>
          <el-form-item :label="t('attendance.leaveTypes.accrualRule')">
            <el-input
              v-model="form.accrualRule"
              :placeholder="t('attendance.leaveTypes.accrualRulePlaceholder')"
            />
          </el-form-item>
        </div>
        <el-form-item :label="t('attendance.leaveTypes.flowCode')">
          <el-select
            v-model="form.flowCode"
            filterable
            allow-create
            clearable
            class="w-full"
            :placeholder="t('attendance.leaveTypes.flowCodePlaceholder')"
          >
            <el-option
              v-for="option in flowCodeOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
          <div class="text-[11px] mt-1" style="color: var(--bf-text-muted);">
            {{ t('attendance.leaveTypes.flowCodeHint') }}
          </div>
        </el-form-item>
        <el-form-item :label="t('attendance.leaveTypes.expireRule')">
          <el-input
            v-model="form.expireRuleText"
            type="textarea"
            :rows="2"
            :placeholder="t('attendance.leaveTypes.expireRulePlaceholder')"
          />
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
