import { useState, useEffect, useRef, useCallback } from 'react';

/**
 * Параметры для анимации прогресса.
 */
interface AnimatedProgressOptions {
  /** Длительность анимации в мс (по умолчанию 500мс) */
  duration?: number;
  /** Минимальный шаг изменения для принудительной анимации */
  minStep?: number;
}

/**
 * Хук для плавной анимации прогресса от текущего значения к целевому.
 * 
 * Использует requestAnimationFrame для плавной интерполяции.
 * 
 * @param targetProgress Целевое значение прогресса (0-100)
 * @param options Опции анимации
 * @returns Текущее анимированное значение прогресса
 */
export function useAnimatedProgress(
  targetProgress: number,
  options: AnimatedProgressOptions = {}
): number {
  const { duration = 500, minStep = 1 } = options;
  
  const [currentProgress, setCurrentProgress] = useState(targetProgress);
  const animationRef = useRef<number | null>(null);
  const startTimeRef = useRef<number | null>(null);
  const startValueRef = useRef<number>(targetProgress);

  // Анимация через requestAnimationFrame
  const animate = useCallback((timestamp: number) => {
    if (startTimeRef.current === null) {
      startTimeRef.current = timestamp;
    }

    const elapsed = timestamp - startTimeRef.current;
    const progress = Math.min(elapsed / duration, 1);
    
    // Easing function (ease-out)
    const eased = 1 - Math.pow(1 - progress, 3);
    
    const startValue = startValueRef.current;
    const diff = targetProgress - startValue;
    const newValue = startValue + diff * eased;
    
    setCurrentProgress(newValue);

    if (progress < 1) {
      animationRef.current = requestAnimationFrame(animate);
    } else {
      setCurrentProgress(targetProgress);
      animationRef.current = null;
      startTimeRef.current = null;
    }
  }, [targetProgress, duration]);

  // Запуск анимации при изменении targetProgress
  useEffect(() => {
    // Если разница слишком мала - не анимируем
    const diff = Math.abs(targetProgress - currentProgress);
    if (diff < minStep && targetProgress !== 100) {
      setCurrentProgress(targetProgress);
      return;
    }

    // Отменяем предыдущую анимацию
    if (animationRef.current !== null) {
      cancelAnimationFrame(animationRef.current);
    }

    // Сбрасываем время анимации
    startTimeRef.current = null;
    startValueRef.current = currentProgress;

    // Запускаем новую анимацию
    animationRef.current = requestAnimationFrame(animate);

    return () => {
      if (animationRef.current !== null) {
        cancelAnimationFrame(animationRef.current);
      }
    };
  }, [targetProgress, animate, minStep, currentProgress]);

  return Math.round(currentProgress * 10) / 10; // Округление до 0.1
}

/**
 * Хук для анимации прогресса нескольких тест-кейсов.
 * 
 * @param targetStates Map<ID, targetProgress>
 * @param options Опции анимации
 * @returns Map<ID, animatedProgress>
 */
export function useAnimatedProgressMap(
  targetStates: Map<string, number>,
  options: AnimatedProgressOptions = {}
): Map<string, number> {
  const [animatedStates, setAnimatedStates] = useState<Map<string, number>>(new Map());
  const animationRef = useRef<Map<string, number>>(new Map());
  const rafRef = useRef<number | null>(null);

  useEffect(() => {
    // Запускаем анимацию для каждого изменённого значения
    targetStates.forEach((target, id) => {
      const current = animatedStates.get(id) || 0;
      animationRef.current.set(id, target);
    });

    // Анимируем все изменения
    if (rafRef.current === null) {
      const animate = () => {
        setAnimatedStates(prev => {
          const newMap = new Map(prev);
          let hasChanges = false;

          animationRef.current.forEach((target, id) => {
            const current = newMap.get(id) || 0;
            const diff = target - current;
            
            if (Math.abs(diff) < 0.5) {
              newMap.set(id, target);
              animationRef.current.delete(id);
            } else {
              // Интерполяция с easing
              const step = diff * 0.15; // 15% от разницы за кадр
              newMap.set(id, current + step);
              hasChanges = true;
            }
          });

          return hasChanges ? newMap : prev;
        });

        if (animationRef.current.size > 0) {
          rafRef.current = requestAnimationFrame(animate);
        } else {
          rafRef.current = null;
        }
      };

      rafRef.current = requestAnimationFrame(animate);
    }

    return () => {
      if (rafRef.current !== null) {
        cancelAnimationFrame(rafRef.current);
        rafRef.current = null;
      }
    };
  }, [targetStates]);

  return animatedStates;
}

export default useAnimatedProgress;