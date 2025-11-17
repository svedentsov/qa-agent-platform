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
  transition?: string; // Теперь transition управляется из хука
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
 * @returns {HighlightStyle} Объект со стилями для элемента-подсветки.
 */
export function useSlidingHighlight(
  containerRef: RefObject<HTMLElement>,
  activeItemId: string | null,
  options: SlidingHighlightOptions = {}
): HighlightStyle {
  const { direction = 'horizontal' } = options;
  const [isInitialLoad, setIsInitialLoad] = useState(true);
  const [style, setStyle] = useState<HighlightStyle>({ transform: '', opacity: 0 });

  const recalculatePosition = useCallback(() => {
    const container = containerRef.current;
    if (!container || !activeItemId) {
      setStyle(s => ({ ...s, opacity: 0 }));
      return;
    }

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
        setStyle({ ...newStyle, transition: 'none' });
        setTimeout(() => setIsInitialLoad(false), 20); // Небольшая задержка для надежности
      } else {
        const transitionProperty = direction === 'horizontal' ? 'width' : 'height';
        setStyle({
          ...newStyle,
          transition: `transform 0.3s cubic-bezier(0.4, 0, 0.2, 1), ${transitionProperty} 0.3s cubic-bezier(0.4, 0, 0.2, 1)`,
        });
      }
    } else {
      setStyle(s => ({ ...s, opacity: 0 }));
    }
  }, [containerRef, activeItemId, direction, isInitialLoad]);

  useLayoutEffect(() => {
    recalculatePosition();
  }, [activeItemId, recalculatePosition, containerRef.current?.children.length]);

  return style;
}
