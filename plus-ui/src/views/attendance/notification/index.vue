<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { Bell, Check, CheckCheck, RefreshCw } from '@lucide/vue';
import { attendanceApi } from '@/api/attendance';
import type { AttNotification } from '@/api/attendance/types';

defineOptions({ name: 'NotificationView' });

const { t } = useI18n();
const router = useRouter();

const rows = ref<AttNotification[]>([]);
const unreadCount = ref(0);
const loading = ref(false);
const onlyUnread = ref(false);
const markingId = ref<number | null>(null);
const markingAll = ref(false);

const visibleRows = computed(() =>
  onlyUnread.value ? rows.value.filter((row) => !row.readFlag) : rows.value,
);

async function load(): Promise<void> {
  loading.value = true;
  try {
    const [listRes, countRes] = await Promise.allSettled([
      attendanceApi.listNotifications(100),
      attendanceApi.getNotificationUnreadCount(),
    ]);
    if (listRes.status === 'fulfilled') rows.value = listRes.value;
    if (countRes.status === 'fulfilled') unreadCount.value = countRes.value.unreadCount;
  } finally {
    loading.value = false;
  }
}

async function handleMarkRead(row: AttNotification): Promise<void> {
  if (row.readFlag) return;
  markingId.value = row.id;
  try {
    await attendanceApi.markNotificationRead(row.id);
    row.readFlag = true;
    unreadCount.value = Math.max(0, unreadCount.value - 1);
  } finally {
    markingId.value = null;
  }
}

async function handleMarkAllRead(): Promise<void> {
  markingAll.value = true;
  try {
    await attendanceApi.markAllNotificationsRead();
    rows.value.forEach((row) => {
      row.readFlag = true;
    });
    unreadCount.value = 0;
    ElMessage.success(t('attendance.notifications.markAllReadSuccess'));
  } finally {
    markingAll.value = false;
  }
}

/** 带 approvalId 的通知点击跳审批页（query id 供审批页定位，暂未消费也无妨），并顺手标已读。 */
async function handleOpen(row: AttNotification): Promise<void> {
  if (!row.readFlag) {
    void handleMarkRead(row);
  }
  if (row.approvalId !== null && row.approvalId !== undefined) {
    await router.push({ path: '/attendance/approvals', query: { id: String(row.approvalId) } });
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
          <Bell class="w-5 h-5" style="color: var(--bf-accent);" />
          <h1 class="text-xl font-bold tracking-tight">
            {{ t('attendance.notifications.title') }}
          </h1>
          <el-tag v-if="unreadCount > 0" type="danger" effect="light">
            {{ t('attendance.notifications.unreadCount', { count: unreadCount }) }}
          </el-tag>
        </div>
        <p class="text-sm mt-1" style="color: var(--bf-text-secondary);">
          {{ t('attendance.notifications.subtitle') }}
        </p>
      </div>
      <div class="flex items-center gap-2">
        <el-button :loading="loading" @click="load">
          <RefreshCw class="w-4 h-4 mr-1.5" />
          {{ t('common.refresh') }}
        </el-button>
        <el-button
          type="primary"
          :loading="markingAll"
          :disabled="unreadCount === 0"
          @click="handleMarkAllRead"
        >
          <CheckCheck class="w-4 h-4 mr-1.5" />
          {{ t('attendance.notifications.markAllRead') }}
        </el-button>
      </div>
    </section>

    <section class="bf-card p-5 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <el-switch v-model="onlyUnread" />
        <span class="text-sm" style="color: var(--bf-text-secondary);">
          {{ t('attendance.notifications.onlyUnread') }}
        </span>
        <span class="text-sm" style="color: var(--bf-text-muted);">
          {{ t('attendance.notifications.total', { count: visibleRows.length }) }}
        </span>
      </div>

      <el-table v-loading="loading" :data="visibleRows" row-key="id" class="w-full">
        <el-table-column :label="t('attendance.notifications.readState')" width="100">
          <template #default="{ row }">
            <el-tag v-if="!row.readFlag" type="danger" effect="light">
              {{ t('attendance.notifications.unread') }}
            </el-tag>
            <span v-else style="color: var(--bf-text-muted);">
              {{ t('attendance.notifications.read') }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.notifications.type')" width="150">
          <template #default="{ row }">
            <el-tag v-if="row.type" effect="light">{{ row.type }}</el-tag>
            <span v-else style="color: var(--bf-text-muted);">-</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.notifications.noticeTitle')" min-width="220">
          <template #default="{ row }">
            <button
              v-if="row.approvalId !== null && row.approvalId !== undefined"
              type="button"
              class="text-left font-medium hover:underline"
              style="color: var(--bf-accent);"
              @click="handleOpen(row as any)"
            >
              {{ row.title || '-' }}
            </button>
            <span v-else :class="row.readFlag ? '' : 'font-medium'">{{ row.title || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('attendance.notifications.content')" min-width="280">
          <template #default="{ row }">
            <span class="break-all">{{ row.content || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.createdAt')" width="180">
          <template #default="{ row }">{{ row.createdAt || '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="150" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="!row.readFlag"
              link
              type="primary"
              size="small"
              :loading="markingId === row.id"
              @click="handleMarkRead(row as any)"
            >
              <Check class="w-3.5 h-3.5 mr-1" />
              {{ t('attendance.notifications.markRead') }}
            </el-button>
            <el-button
              v-if="row.approvalId !== null && row.approvalId !== undefined"
              link
              type="primary"
              size="small"
              @click="handleOpen(row as any)"
            >
              {{ t('attendance.notifications.viewApproval') }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p v-if="!visibleRows.length && !loading" class="text-sm" style="color: var(--bf-text-muted);">
        {{
          onlyUnread
            ? t('attendance.notifications.emptyUnread')
            : t('attendance.notifications.empty')
        }}
      </p>
    </section>
  </div>
</template>
