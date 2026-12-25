import { useUserStore } from '@/store/modules/user';

/**
 * 考勤页面 auth 适配层：BootFather 版页面用 useAuthStore（SUPER_ADMIN/HR/STAFF_MEMBER），
 * 这里映射到若依 user store 的 roles/permissions（superadmin/hr/dept_manager/employee）。
 */
const ROLE_MAP: Record<string, string[]> = {
  SUPER_ADMIN: ['superadmin', 'admin'],
  HR: ['hr'],
  DEPT_MANAGER: ['dept_manager'],
  STAFF_MEMBER: ['employee']
};

export function useAuthStore() {
  const user = useUserStore();
  return {
    get subject() {
      return { userId: user.userId ? Number(user.userId) : null };
    },
    hasRole(role: string): boolean {
      const mapped = ROLE_MAP[role] ?? [role.toLowerCase()];
      return mapped.some((r) => user.roles.includes(r));
    },
    hasPermission(perm: string): boolean {
      return user.permissions.includes('*:*:*') || user.permissions.includes(perm);
    }
  };
}
