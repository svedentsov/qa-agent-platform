import { useState, useCallback } from 'react';

/**
 * Утилитарная функция для перемещения элемента в массиве
 * @param list - исходный массив
 * @param index - индекс элемента для перемещения
 * @param direction - направление перемещения ('up' или 'down')
 * @returns новый массив с перемещённым элементом
 */
export const moveListItem = <T>(
  list: T[],
  index: number,
  direction: 'up' | 'down'
): T[] => {
  if (direction === 'up' && index === 0) return list;
  if (direction === 'down' && index === list.length - 1) return list;

  const newList = [...list];
  const targetIndex = direction === 'up' ? index - 1 : index + 1;
  [newList[index], newList[targetIndex]] = [newList[targetIndex], newList[index]];
  return newList;
};

/**
 * Хук для управления списком с возможностью перемещения элементов
 * @param initialList - начальный список
 * @returns объект с состоянием списка и функциями управления
 */
export const useListReorder = <T>(initialList: T[]) => {
  const [list, setList] = useState<T[]>(initialList);

  /**
   * Переместить элемент в указанном направлении
   */
  const moveItem = useCallback((index: number, direction: 'up' | 'down') => {
    setList(prev => moveListItem(prev, index, direction));
  }, []);

  /**
   * Добавить элемент в конец списка
   */
  const addItem = useCallback((item: T) => {
    setList(prev => [...prev, item]);
  }, []);

  /**
   * Добавить элемент по указанному индексу
   */
  const insertItem = useCallback((item: T, index: number) => {
    setList(prev => {
      const newList = [...prev];
      newList.splice(index, 0, item);
      return newList;
    });
  }, []);

  /**
   * Удалить элемент по индексу
   */
  const removeItem = useCallback((index: number) => {
    setList(prev => prev.filter((_, i) => i !== index));
  }, []);

  /**
   * Обновить элемент по индексу
   */
  const updateItem = useCallback((index: number, newItem: T) => {
    setList(prev => {
      const newList = [...prev];
      newList[index] = newItem;
      return newList;
    });
  }, []);

  /**
   * Заменить весь список
   */
  const replaceList = useCallback((newList: T[]) => {
    setList(newList);
  }, []);

  /**
   * Сбросить список к начальному состоянию
   */
  const resetList = useCallback(() => {
    setList(initialList);
  }, [initialList]);

  /**
   * Проверка, можно ли переместить элемент вверх
   */
  const canMoveUp = useCallback((index: number) => index > 0, []);

  /**
   * Проверка, можно ли переместить элемент вниз
   */
  const canMoveDown = useCallback((index: number) => index < list.length - 1, [list.length]);

  return {
    list,
    setList,
    moveItem,
    addItem,
    insertItem,
    removeItem,
    updateItem,
    replaceList,
    resetList,
    canMoveUp,
    canMoveDown,
    length: list.length,
  };
};

export default useListReorder;
