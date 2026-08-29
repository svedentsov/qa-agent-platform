import { useState, useCallback, useRef, useEffect, useMemo } from 'react';
import styles from '../styles/Table.module.css';

export interface DragSelectionOptions {
  /** Список ID элементов в порядке отображения */
  itemIds: string[];
  /** Текущее выделение */
  selectedIds: Set<string>;
  /** Функция для обновления выделения */
  onSelectIds: (ids: Set<string>) => void;
  /** Функция для выбора/снятия выбора одной строки */
  onSelectRow: (id: string) => void;
  /** Ref контейнера таблицы для вычисления координат */
  containerRef?: React.RefObject<HTMLElement | null>;
  selectOnMouseUpWithoutDrag?: boolean;
  onSelectionRectChange?: (rect: SelectionRect | null) => void;
  trackSelectionRectState?: boolean;
}

export interface DragSelectionState {
  /** Находится ли пользователь в режиме выделения */
  isSelecting: boolean;
  /** ID элемента, с которого началось выделение */
  startId: string | null;
  /** ID элемента, на котором сейчас курсор */
  currentId: string | null;
  /** Была ли первая строка выбрана до начала выделения */
  wasStartSelected: boolean;
  /** Было ли реальное перетаскивание (смена строки) */
  hasDragged: boolean;
  operation: 'toggle' | 'select';
  mode: 'row' | 'area';
}

export interface SelectionRect {
  left: number;
  top: number;
  width: number;
  height: number;
}

export interface UseDragSelectionResult {
  isSelecting: boolean;
  hasDragged: boolean;
  startId: string | null;
  currentId: string | null;
  selectionRect: SelectionRect | null;
  startSelection: (id: string, operation?: 'toggle' | 'select') => (e: React.MouseEvent) => void;
  startAreaSelection: (e: React.MouseEvent) => void;
  updateSelection: (id: string) => void;
  updateSelectionRect: (e: React.MouseEvent) => void;
  endSelection: () => void;
}

const doSetsMatch = (left: Set<string>, right: Set<string>): boolean => {
  if (left.size !== right.size) {
    return false;
  }

  for (const id of left) {
    if (!right.has(id)) {
      return false;
    }
  }

  return true;
};

const doRectsIntersect = (elementRect: DOMRect, selectionRect: SelectionRect): boolean => {
  if (elementRect.width <= 0 || elementRect.height <= 0) {
    return false;
  }

  const selectionRight = selectionRect.left + selectionRect.width;
  const selectionBottom = selectionRect.top + selectionRect.height;

  return (
    elementRect.right >= selectionRect.left &&
    elementRect.left <= selectionRight &&
    elementRect.bottom >= selectionRect.top &&
    elementRect.top <= selectionBottom
  );
};

/**
 * Хук для управления выделением строк перетаскиванием (drag selection)
 */
export function useDragSelection({
  itemIds,
  selectedIds,
  onSelectIds,
  onSelectRow,
  containerRef,
  selectOnMouseUpWithoutDrag = true,
  onSelectionRectChange,
  trackSelectionRectState = true,
}: DragSelectionOptions): UseDragSelectionResult {
  const [state, setState] = useState<DragSelectionState>({
    isSelecting: false,
    startId: null,
    currentId: null,
    wasStartSelected: false,
    hasDragged: false,
    operation: 'toggle',
    mode: 'row',
  });

  // Состояние для прямоугольника выделения
  const [selectionRect, setSelectionRect] = useState<SelectionRect | null>(null);

  // Ref для хранения начального выделения при начале drag
  const initialSelectionRef = useRef<Set<string> | null>(null);
  
  // Ref для хранения начальных координат мыши
  const startCoordsRef = useRef<{ x: number; y: number } | null>(null);
  const itemIdSet = useMemo(() => new Set(itemIds), [itemIds]);

  const publishSelectionRect = useCallback((rect: SelectionRect | null) => {
    if (trackSelectionRectState) {
      setSelectionRect(rect);
    }
    onSelectionRectChange?.(rect);
  }, [onSelectionRectChange, trackSelectionRectState]);

  const updateAreaSelection = useCallback((rect: SelectionRect) => {
    const container = containerRef?.current;
    if (!container) {
      return;
    }

    const intersectingIds = new Set<string>();
    const rowElements = container.querySelectorAll<HTMLElement>('[data-row-id]');

    rowElements.forEach((element) => {
      const id = element.getAttribute('data-row-id');
      if (!id || !itemIdSet.has(id)) {
        return;
      }

      if (doRectsIntersect(element.getBoundingClientRect(), rect)) {
        intersectingIds.add(id);
      }
    });

    const nextSelection = new Set(initialSelectionRef.current || []);
    itemIds.forEach((id) => {
      if (!intersectingIds.has(id)) {
        return;
      }

      if (state.operation === 'toggle' && initialSelectionRef.current?.has(id)) {
        nextSelection.delete(id);
      } else {
        nextSelection.add(id);
      }
    });

    if (!doSetsMatch(nextSelection, selectedIds)) {
      onSelectIds(nextSelection);
    }
  }, [containerRef, itemIdSet, itemIds, onSelectIds, selectedIds, state.operation]);

  /**
   * Начинает режим выделения с указанного элемента
   */
  const startSelection = useCallback((id: string, operation: 'toggle' | 'select' = 'toggle') => (e: React.MouseEvent) => {
    const wasSelected = selectedIds.has(id);
    
    setState({
      isSelecting: true,
      startId: id,
      currentId: id,
      wasStartSelected: wasSelected,
      hasDragged: false,
      operation,
      mode: 'row',
    });

    // Сохраняем текущее выделение как базовое
    initialSelectionRef.current = new Set(selectedIds);
    
    // Сохраняем начальные координаты мыши (viewport coordinates)
    startCoordsRef.current = { x: e.clientX, y: e.clientY };
    
    // Инициализируем прямоугольник (пока нулевого размера) в viewport space
    publishSelectionRect({
      left: e.clientX,
      top: e.clientY,
      width: 0,
      height: 0,
    });
  }, [publishSelectionRect, selectedIds]);

  const startAreaSelection = useCallback((e: React.MouseEvent) => {
    setState({
      isSelecting: true,
      startId: null,
      currentId: null,
      wasStartSelected: false,
      hasDragged: false,
      operation: 'select',
      mode: 'area',
    });

    initialSelectionRef.current = new Set(selectedIds);
    startCoordsRef.current = { x: e.clientX, y: e.clientY };

    publishSelectionRect({
      left: e.clientX,
      top: e.clientY,
      width: 0,
      height: 0,
    });
  }, [publishSelectionRect, selectedIds]);

  /**
   * Обновляет текущий элемент при перемещении мыши
   */
  const updateSelection = useCallback((id: string) => {
    if (!state.isSelecting) {
      return;
    }

    if (state.mode === 'area') {
      return;
    }

    if (state.startId === null) {
      const wasSelected = selectedIds.has(id);
      const newSelection = new Set(initialSelectionRef.current || []);
      if (state.operation === 'toggle' && wasSelected) {
        newSelection.delete(id);
      } else {
        newSelection.add(id);
      }

      setState(prev => ({
        ...prev,
        startId: id,
        currentId: id,
        wasStartSelected: wasSelected,
        hasDragged: true,
      }));
      onSelectIds(newSelection);
      return;
    }

    // Если переместились на другую строку - отмечаем что было перетаскивание
    if (state.currentId !== id) {
      setState(prev => ({ ...prev, currentId: id, hasDragged: true }));
    }

    // Если не было перетаскивания и всё ещё на той же строке - не делаем ничего
    if (state.currentId === id) {
      return;
    }

    const startIndex = itemIds.indexOf(state.startId);
    const currentIndex = itemIds.indexOf(id);

    if (startIndex === -1 || currentIndex === -1) {
      return;
    }

    // Определяем диапазон выделения
    const minIndex = Math.min(startIndex, currentIndex);
    const maxIndex = Math.max(startIndex, currentIndex);

    // Создаем новое выделение на основе начального
    const newSelection = new Set(initialSelectionRef.current || []);

    // Для всех элементов в диапазоне применяем операцию
    for (let i = minIndex; i <= maxIndex; i++) {
      const itemId = itemIds[i];
      if (state.operation === 'toggle' && state.wasStartSelected) {
        // Если начальный элемент был выбран - снимаем выделение с диапазона
        newSelection.delete(itemId);
      } else {
        // Если начальный элемент не был выбран - выделяем диапазон
        newSelection.add(itemId);
      }
    }

    onSelectIds(newSelection);
  }, [state.isSelecting, state.mode, state.startId, state.currentId, state.wasStartSelected, state.operation, itemIds, onSelectIds, selectedIds]);

  /**
   * Обновляет прямоугольник выделения при движении мыши
   */
  const updateSelectionRect = useCallback((e: React.MouseEvent) => {
    if (!state.isSelecting || !startCoordsRef.current) {
      return;
    }

    // Используем viewport coordinates (clientX, clientY) для position: fixed
    const startX = startCoordsRef.current.x;
    const startY = startCoordsRef.current.y;
    const currentX = e.clientX;
    const currentY = e.clientY;

    // Вычисляем координаты прямоугольника (учитывая направление движения)
    const left = Math.min(startX, currentX);
    const top = Math.min(startY, currentY);
    const width = Math.abs(currentX - startX);
    const height = Math.abs(currentY - startY);
    const nextRect = { left, top, width, height };

    publishSelectionRect(nextRect);
    
    // Отмечаем что было перетаскивание если есть движение
    if (width > 5 || height > 5) {
      setState(prev => {
        if (!prev.hasDragged) {
          return { ...prev, hasDragged: true };
        }
        return prev;
      });

      if (state.mode === 'area') {
        updateAreaSelection(nextRect);
      }
    }
  }, [publishSelectionRect, state.isSelecting, state.mode, updateAreaSelection]);

  /**
   * Завершает режим выделения
   */
  const endSelection = useCallback(() => {
    if (state.isSelecting) {
      // Если было перетаскивание - выделение уже обновлено в updateSelection
      // Если не было перетаскивания - это был обычный клик, обрабатываем через onSelectRow
      if (selectOnMouseUpWithoutDrag && !state.hasDragged && state.startId) {
        onSelectRow(state.startId);
      }
      
      setState({
        isSelecting: false,
        startId: null,
        currentId: null,
        wasStartSelected: false,
        hasDragged: false,
        operation: 'toggle',
        mode: 'row',
      });
      initialSelectionRef.current = null;
      startCoordsRef.current = null;
      publishSelectionRect(null);
    }
  }, [state.isSelecting, state.hasDragged, state.startId, onSelectRow, publishSelectionRect, selectOnMouseUpWithoutDrag]);

  // Глобальный обработчик для завершения выделения при отпускании кнопки
  useEffect(() => {
    const handleMouseUp = () => {
      endSelection();
    };

    if (state.isSelecting) {
      window.addEventListener('mouseup', handleMouseUp);
      // Предотвращаем выделение текста при drag selection
      if (state.hasDragged) {
        // A class keeps the gesture compatible with `style-src-attr 'none'`.
        document.body.classList.add(styles.dragSelectionDocument);
      }
    }

    return () => {
      window.removeEventListener('mouseup', handleMouseUp);
      document.body.classList.remove(styles.dragSelectionDocument);
    };
  }, [state.isSelecting, state.hasDragged, endSelection]);

  return {
    isSelecting: state.isSelecting,
    hasDragged: state.hasDragged,
    startId: state.startId,
    currentId: state.currentId,
    selectionRect,
    startSelection,
    startAreaSelection,
    updateSelection,
    updateSelectionRect,
    endSelection,
  };
}
