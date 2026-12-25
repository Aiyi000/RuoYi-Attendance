/**
 * 排班表员工行顺序（移植自原考勤前端 src/scheduling/employeeOrder.js，TS 化）。
 * 部门判定改用 deptId（原系统用部门名字符串，平台部门是 IAM 树、按 id 更稳）。
 */

export interface OrderableRow {
  id: number;
  deptId: number | null;
}

/**
 * 在同一部门内把 fromId 行移到 targetId 的 before/after，不动其他部门的行。
 * 跨部门或无变化时原样返回 rows（引用相等，调用方据此判断是否真的变了）。
 */
export function insertEmployee<T extends OrderableRow>(
  rows: T[],
  fromId: number,
  targetId: number,
  edge: 'before' | 'after',
): T[] {
  if (fromId === targetId) return rows;
  const employee = rows.find((row) => row.id === fromId);
  const target = rows.find((row) => row.id === targetId);
  if (!employee || !target || employee.deptId !== target.deptId) return rows;
  const department = rows.filter((row) => row.deptId === employee.deptId && row !== employee);
  department.splice(department.indexOf(target) + (edge === 'after' ? 1 : 0), 0, employee);
  let index = 0;
  const reordered = rows.map((row) =>
    row.deptId === employee.deptId ? (department[index++] as T) : row,
  );
  return reordered.every((row, i) => row === rows[i]) ? rows : reordered;
}
