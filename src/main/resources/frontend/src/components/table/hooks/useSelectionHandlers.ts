import { useCallback } from 'react';
import { useDragSelection, UseDragSelectionResult } from './useDragSelection';

export interface UseSelectionHandlersOptions<T> {
  /** Список элементов */
  items: T[];
  /** Функция для получения ID элемента */
  getItemId: (item: T) => string;
  /** Текущее выделение */
  selectedIds: Set<string>;
  /** Функция для обновления выделения */
  onSelectIds: (ids: Set<string>) => void;
  /** Функция для выбора/снятия выбора одной строки (опционально) */
  onSelectRow?: (id: string) => void;
  /** Ref контейнера для вычисления координат */
  containerRef: React.RefObject<HTMLElement | null>;
  /** CSS-класс для ячейки чекбокса (для исключения из drag selection) */
  checkboxCellClass?: string;
}

export interface SelectionHandlers {
  /** Обработчик начала drag selection для элемента */
  handleMouseDown: (id: string) => (e: React.MouseEvent) => void;
  /** Обработчик наведения мыши при drag selection */
  handleMouseEnter: (id: string) => () => void;
  /** Обработчик движения мыши для обновления рамки */
  handleMouseMove: (e: React.MouseEvent) => void;
  /** Состояние drag selection */
  dragState: {
    isSelecting: boolean;
    hasDragged: boolean;
    selectionRect: UseDragSelectionResult['selectionRect'];
  };
}

/**
 * Хук для создания обработчиков событий выделения (drag selection)
 * Инкапсулирует логику взаимодействия с useDragSelection
 */
export function useSelectionHandlers<T>({
  items,
  getItemId,
  selectedIds,
  onSelectIds,
  onSelectRow,
  containerRef,
  checkboxCellClass = 'checkboxCell',
}: UseSelectionHandlersOptions<T>): SelectionHandlers {
  // Получаем список ID в порядке отображения
  const itemIds = items.map(item => getItemId(item));

  // Функция переключения выделения строки
  const handleSelectRow = useCallback((id: string) => {
    if (onSelectRow) {
      onSelectRow(id);
    } else {
      onSelectIds(
        new Set(
          selectedIds.has(id)
            ? [...selectedIds].filter(x => x !== id)
            : [...selectedIds, id]
        )
      );
    }
  }, [onSelectRow, onSelectIds, selectedIds]);

  // Drag selection hook
  const {
    isSelecting,
    hasDragged,
    selectionRect,
    startSelection,
    updateSelection,
    updateSelectionRect,
  } = useDragSelection({
    itemIds,
    selectedIds,
    onSelectIds,
    onSelectRow: handleSelectRow,
    containerRef,
  });

  // Обработчик начала drag selection для элемента
  const handleMouseDown = useCallback((id: string) => (e: React.MouseEvent) => {
    // Проверяем, что клик был по элементу (не по ссылке, кнопке или интерактивному элементу)
    const target = e.target as HTMLElement;
    const isInteractiveElement = 
      target.closest('a') || 
      target.closest('button') || 
      target.closest('input') ||
      target.closest('textarea') ||
      target.closest('select') ||
      target.closest('[role="button"]') ||
      target.closest(`.${checkboxCellClass}`);
    
    if (!isInteractiveElement && e.button === 0 && e.shiftKey) {
      startSelection(id)(e);
    }
  }, [startSelection, checkboxCellClass]);

  // Обработчик наведения мыши при drag selection
  const handleMouseEnter = useCallback((id: string) => () => {
    updateSelection(id);
  }, [updateSelection]);

  // Обработчик движения мыши для обновления рамки
  const handleMouseMove = useCallback((e: React.MouseEvent) => {
    updateSelectionRect(e);
  }, [updateSelectionRect]);

  return {
    handleMouseDown,
    handleMouseEnter,
    handleMouseMove,
    dragState: {
      isSelecting,
      hasDragged,
      selectionRect,
    },
  };
}
