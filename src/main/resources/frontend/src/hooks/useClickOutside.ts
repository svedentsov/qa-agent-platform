import { useEffect, RefObject, useRef } from 'react';

type Event = MouseEvent | TouchEvent;

/**
 * Кастомный хук, который отслеживает клики за пределами указанного элемента.
 * Эта версия оптимизирована с использованием useRef для предотвращения лишнего
 * пересоздания обработчиков событий при ререндерах родительского компонента.
 *
 * @param {RefObject<HTMLElement>} ref - Ref-объект, указывающий на DOM-элемент, для которого нужно отслеживать клики снаружи.
 * @param {() => void} handler - Функция, которая будет вызвана при клике за пределами элемента.
 */
export function useClickOutside(ref: RefObject<HTMLElement>, handler: () => void) {
  // Используем ref для хранения последней версии обработчика,
  // чтобы избежать его включения в зависимости useEffect.
  const savedHandler = useRef(handler);

  useEffect(() => {
    savedHandler.current = handler;
  }, [handler]);

  useEffect(() => {
    const listener = (event: Event) => {
      // Ничего не делаем, если ref не существует или клик был внутри самого элемента
      if (!ref.current || ref.current.contains(event.target as Node)) {
        return;
      }
      // Вызываем всегда актуальную версию обработчика из ref
      savedHandler.current();
    };

    document.addEventListener('mousedown', listener);
    document.addEventListener('touchstart', listener);

    return () => {
      document.removeEventListener('mousedown', listener);
      document.removeEventListener('touchstart', listener);
    };
  }, [ref]); // Эффект теперь зависит только от стабильного ref
}
