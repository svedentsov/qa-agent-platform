import { useState, useLayoutEffect, RefObject, useCallback } from 'react';

/**
 * @interface HighlightStyle
 * @description Стиль для позиционирования и размера анимированного элемента.
 */
interface HighlightStyle {
  transform: string;
  width?: string;
  height?: string;
  opacity: number;
  transition?: string;
}

/**
 * @interface SlidingHighlightOptions
 * @description Опции для хука useSlidingHighlight.
 */
interface SlidingHighlightOptions {
  direction?: 'horizontal' | 'vertical';
}

/**
 * Кастомный хук для вычисления стилей анимированного "ползунка" (highlight).
 * Он отслеживает активный элемент внутри контейнера и возвращает CSS-трансформации
 * для плавного перемещения и изменения размера элемента-подсветки.
 *
 * @param containerRef Ref-объект на родительский flex-контейнер.
 * @param activeItemId Уникальный идентификатор активного дочернего элемента.
 * @param options Опции для настройки направления анимации.
 * @param dependencies Дополнительный массив зависимостей, изменение которых должно триггерить пересчет позиции.
 * @returns {HighlightStyle} Объект со стилями для элемента-подсветки.
 */
export function useSlidingHighlight(
  containerRef: RefObject<HTMLElement>,
  activeItemId: string | null,
  options: SlidingHighlightOptions = {},
  dependencies: any[] = []
): HighlightStyle {
  const { direction = 'horizontal' } = options;
  const [isInitialLoad, setIsInitialLoad] = useState(true);
  const [style, setStyle] = useState<HighlightStyle>({ transform: '', opacity: 0 });

  const recalculatePosition = useCallback(() => {
    // Используем requestAnimationFrame для гарантии того, что DOM уже отрисован
    // Это критично при F5, когда список появляется асинхронно после загрузки данных
    requestAnimationFrame(() => {
        const container = containerRef.current;
        if (!container || !activeItemId) {
          setStyle(s => ({ ...s, opacity: 0 }));
          return;
        }

        // Ищем элемент, соответствующий activeItemId
        const activeButton = container.querySelector(`[data-highlight-id="${activeItemId}"]`) as HTMLElement;

        if (activeButton) {
          const newStyle: Omit<HighlightStyle, 'transition'> = {
            opacity: 1,
            transform: direction === 'horizontal'
              ? `translateX(${activeButton.offsetLeft}px)`
              : `translateY(${activeButton.offsetTop}px)`,
            ...(direction === 'horizontal' && { width: `${activeButton.offsetWidth}px` }),
            ...(direction === 'vertical' && { height: `${activeButton.offsetHeight}px` }),
          };

          if (isInitialLoad) {
            // При первой загрузке (или появлении после F5) отключаем анимацию
            setStyle({ ...newStyle, transition: 'none' });
            // Даем небольшую задержку перед включением анимаций
            setTimeout(() => setIsInitialLoad(false), 50);
          } else {
            const transitionProperty = direction === 'horizontal' ? 'width' : 'height';
            setStyle({
              ...newStyle,
              transition: `transform 0.3s cubic-bezier(0.4, 0, 0.2, 1), ${transitionProperty} 0.3s cubic-bezier(0.4, 0, 0.2, 1)`,
            });
          }
        } else {
          // Если активный элемент не найден в DOM (например, при фильтрации), скрываем подсветку
          setStyle(s => ({ ...s, opacity: 0 }));
        }
    });
  }, [containerRef, activeItemId, direction, isInitialLoad]);

  useLayoutEffect(() => {
    recalculatePosition();

    // Добавляем ResizeObserver для отслеживания изменений размеров контейнера (например, при загрузке шрифтов)
    const container = containerRef.current;
    let resizeObserver: ResizeObserver | null = null;

    if (container) {
        resizeObserver = new ResizeObserver(() => {
            recalculatePosition();
        });
        resizeObserver.observe(container);
    }

    return () => {
        if (resizeObserver) {
            resizeObserver.disconnect();
        }
    };
  }, [activeItemId, recalculatePosition, containerRef.current?.children.length, ...dependencies]);

  return style;
}
