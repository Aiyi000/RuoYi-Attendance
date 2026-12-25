/**
 * 批量排班预览工具（移植自原考勤前端 src/scheduling/bulkScheduling.js，TS 化）。
 */

export interface BulkCell {
  employeeId: number;
  date: string;
  shiftId: number | null;
}

export interface BulkPreview {
  employeeCount: number;
  cellCount: number;
  from: string;
  to: string;
  changes: BulkCell[];
}

/** 预览一批格子应用后的影响：覆盖人数/格数/日期范围/实际改动（与现值不同的格）。 */
export function previewBatch(
  cells: BulkCell[],
  getShift: (employeeId: number, date: string) => number | null,
): BulkPreview {
  const dates = cells.map((cell) => cell.date).sort();
  return {
    employeeCount: new Set(cells.map((cell) => cell.employeeId)).size,
    cellCount: cells.length,
    from: dates[0] ?? '',
    to: dates[dates.length - 1] ?? '',
    changes: cells.filter((cell) => getShift(cell.employeeId, cell.date) !== cell.shiftId),
  };
}

/**
 * 复制上周的日期对：monday 为目标周周一，返回目标周 7 天与源周对应日的配对。
 * 源周必须完整落在当月 days 内，否则返回空（不可复制）。
 */
export function weekPairs(days: string[], monday: string): Array<{ from: string; to: string }> {
  const first = days.indexOf(monday);
  if (first < 7 || new Date(`${monday}T00:00:00`).getDay() !== 1) return [];
  return days.slice(first, first + 7).map((to, i) => ({ from: days[first + i - 7] as string, to }));
}
