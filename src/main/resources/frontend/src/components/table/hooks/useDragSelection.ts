import { useState, useCallback, useRef, useEffect } from 'react';

export interface DragSelectionOptions {
  /** Список ID элементов в порядке отображения */
  itemIds: string[];
  /** Текущее выделение */
  selectedIds: Set<string>;
  /** Функция для обновления выделения */
  onSelectIds: (ids: Set<string>) => void;
  /** Функция для выбора/снятия выбора одной строки */
  onSelectRow: (id: string) => void;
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
}

/**
 * Хук для управления выделением строк перетаскиванием (drag selection)
 */
export function useDragSelection({
  itemIds,
  selectedIds,
  onSelectIds,
  onSelectRow,
}: DragSelectionOptions) {
  const [state, setState] = useState<DragSelectionState>({
    isSelecting: false,
    startId: null,
    currentId: null,
    wasStartSelected: false,
    hasDragged: false,
  });

  // Ref для хранения начального выделения при начале drag
  const initialSelectionRef = useRef<Set<string> | null>(null);

  /**
   * Начинает режим выделения с указанного элемента
   */
  const startSelection = useCallback((id: string) => {
    const wasSelected = selectedIds.has(id);
    
    setState({
      isSelecting: true,
      startId: id,
      currentId: id,
      wasStartSelected: wasSelected,
      hasDragged: false,
    });

    // Сохраняем текущее выделение как базовое
    initialSelectionRef.current = new Set(selectedIds);
  }, [selectedIds]);

  /**
   * Обновляет текущий элемент при перемещении мыши
   */
  const updateSelection = useCallback((id: string) => {
    if (!state.isSelecting || state.startId === null) {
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
      if (state.wasStartSelected) {
        // Если начальный элемент был выбран - снимаем выделение с диапазона
        newSelection.delete(itemId);
      } else {
        // Если начальный элемент не был выбран - выделяем диапазон
        newSelection.add(itemId);
      }
    }

    onSelectIds(newSelection);
  }, [state.isSelecting, state.startId, state.currentId, state.wasStartSelected, itemIds, onSelectIds]);

  /**
   * Завершает режим выделения
   */
  const endSelection = useCallback(() => {
    if (state.isSelecting) {
      // Если было перетаскивание - выделение уже обновлено в updateSelection
      // Если не было перетаскивания - это был обычный клик, обрабатываем через onSelectRow
      if (!state.hasDragged && state.startId) {
        onSelectRow(state.startId);
      }
      
      setState({
        isSelecting: false,
        startId: null,
        currentId: null,
        wasStartSelected: false,
        hasDragged: false,
      });
      initialSelectionRef.current = null;
    }
  }, [state.isSelecting, state.hasDragged, state.startId, onSelectRow]);

  // Глобальный обработчик для завершения выделения при отпускании кнопки
  useEffect(() => {
    const handleMouseUp = () => {
      endSelection();
    };

    if (state.isSelecting) {
      window.addEventListener('mouseup', handleMouseUp);
      // Предотвращаем выделение текста при drag selection
      document.body.style.userSelect = 'none';
    }

    return () => {
      window.removeEventListener('mouseup', handleMouseUp);
      document.body.style.userSelect = '';
    };
  }, [state.isSelecting, endSelection]);

  return {
    isSelecting: state.isSelecting,
    hasDragged: state.hasDragged,
    startId: state.startId,
    currentId: state.currentId,
    startSelection,
    updateSelection,
    endSelection,
  };
}