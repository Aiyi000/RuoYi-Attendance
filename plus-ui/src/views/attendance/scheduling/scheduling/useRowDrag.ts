import { onBeforeUnmount, shallowRef, type Ref, type ShallowRef } from 'vue';

/**
 * 排班表行拖拽排序（移植自原考勤前端 src/scheduling/useRowDrag.js，TS 化）。
 * Pointer Events 实现：把手按下拖动、命中行高亮 before/after、靠边自动滚动、Esc 取消。
 */

export interface RowDropTarget {
  id: number;
  edge: 'before' | 'after';
  allowed: boolean;
}

interface PointerState {
  id: number;
  handle: HTMLElement;
  pointerId: number;
  startX: number;
  startY: number;
  x: number;
  y: number;
}

export interface UseRowDrag {
  sourceId: ShallowRef<number | null>;
  target: ShallowRef<RowDropTarget | null>;
  start: (id: number, event: PointerEvent) => void;
  move: (event: PointerEvent) => void;
  finish: (event: PointerEvent) => void;
  cancel: () => boolean;
}

export function useRowDrag(
  viewport: Ref<HTMLElement | null>,
  sameDepartment: (fromId: number, toId: number) => boolean,
  onDrop: (fromId: number, drop: RowDropTarget) => void,
): UseRowDrag {
  const sourceId = shallowRef<number | null>(null);
  const target = shallowRef<RowDropTarget | null>(null);
  let pointer: PointerState | null = null;
  let frame = 0;

  function start(id: number, event: PointerEvent): void {
    if (!event.isPrimary || event.button !== 0 || pointer) return;
    const handle = event.currentTarget as HTMLElement;
    handle.setPointerCapture(event.pointerId);
    pointer = {
      id,
      handle,
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      x: event.clientX,
      y: event.clientY,
    };
  }

  function hit(): RowDropTarget | null {
    if (!pointer || !viewport.value) return null;
    const row = document
      .elementFromPoint(pointer.x, pointer.y)
      ?.closest<HTMLElement>('tr[data-employee-id]');
    if (!row || !viewport.value.contains(row)) return null;
    const id = Number(row.dataset.employeeId);
    if (id === pointer.id) return null;
    const box = row.getBoundingClientRect();
    return {
      id,
      edge: pointer.y < box.top + box.height / 2 ? 'before' : 'after',
      allowed: sameDepartment(pointer.id, id),
    };
  }

  function updateTarget(): void {
    const next = hit();
    const previous = target.value;
    if (
      next?.id !== previous?.id ||
      next?.edge !== previous?.edge ||
      next?.allowed !== previous?.allowed
    ) {
      target.value = next;
    }
  }

  function scrollFrame(): void {
    const el = viewport.value;
    if (!el || !pointer) {
      frame = 0;
      return;
    }
    const { left, right, top, bottom } = el.getBoundingClientRect();
    const edge = 44;
    const before = el.scrollTop;
    if (pointer.x >= left && pointer.x <= right && pointer.y >= top && pointer.y <= bottom) {
      if (pointer.y < top + edge) el.scrollTop -= Math.ceil((top + edge - pointer.y) / 3);
      else if (pointer.y > bottom - edge) {
        el.scrollTop += Math.ceil((pointer.y - bottom + edge) / 3);
      }
    }
    updateTarget();
    frame = el.scrollTop !== before ? requestAnimationFrame(scrollFrame) : 0;
  }

  function move(event: PointerEvent): void {
    if (!pointer || pointer.pointerId !== event.pointerId) return;
    pointer.x = event.clientX;
    pointer.y = event.clientY;
    if (
      sourceId.value === null &&
      Math.hypot(pointer.x - pointer.startX, pointer.y - pointer.startY) >= 5
    ) {
      sourceId.value = pointer.id;
    }
    if (sourceId.value !== null && frame === 0) frame = requestAnimationFrame(scrollFrame);
  }

  function cancel(): boolean {
    if (!pointer) return false;
    const { handle, pointerId } = pointer;
    pointer = null;
    if (handle.hasPointerCapture(pointerId)) handle.releasePointerCapture(pointerId);
    cancelAnimationFrame(frame);
    frame = 0;
    sourceId.value = null;
    target.value = null;
    return true;
  }

  function finish(event: PointerEvent): void {
    if (!pointer || pointer.pointerId !== event.pointerId) return;
    const fromId = sourceId.value;
    pointer.x = event.clientX;
    pointer.y = event.clientY;
    const drop = fromId === null ? null : hit();
    cancel();
    if (fromId !== null && drop) onDrop(fromId, drop);
  }

  onBeforeUnmount(() => {
    cancel();
  });
  return { sourceId, target, start, move, finish, cancel };
}
