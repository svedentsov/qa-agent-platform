import React, { useState, useCallback, useRef, useLayoutEffect, useMemo, useEffect, useId } from 'react';
import { createPortal } from 'react-dom';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from '../styles/Table.module.css';

export type EnrichmentStatus =
  | 'idle'
  | 'queued'
  | 'processing'
  | 'paused'
  | 'completed'
  | 'failed';

export interface MiniProgressProps {
  value: number; // 0-100
  ariaLabel?: string;
  showValue?: boolean;
  className?: string;
  status?: EnrichmentStatus;
  animated?: boolean;
  /** Показывать indeterminate-анимацию (бегущая полоска) */
  indeterminate?: boolean;
  /** Оставшееся время в миллисекундах */
  remainingTime?: number;
  /** Показывать текст статуса */
  showStatusText?: boolean;
  /** Кастомный текст статуса */
  statusText?: string;
  /** Кастомное содержимое подсказки */
  tooltipContent?: React.ReactNode;
  /** Отключить анимацию перехода (для мгновенного сброса в 0) */
  noTransition?: boolean;
}

/**
 * Форматирует оставшееся время для отображения
 */
function formatRemainingTime(ms: number): string {
  if (ms <= 0) {
    return 'почти готово';
  }
  
  const seconds = Math.ceil(ms / 1000);
  
  if (seconds < 60) {
    return `~${seconds} сек`;
  }
  
  const minutes = Math.ceil(seconds / 60);
  return `~${minutes} мин`;
}

export const MiniProgress: React.FC<MiniProgressProps> = ({
  value,
  ariaLabel,
  showValue = false,
  className = '',
  status = 'idle',
  animated = false,
  indeterminate = false,
  remainingTime,
  showStatusText = false,
  statusText,
  tooltipContent,
  noTransition = false,
}) => {
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const containerRef = useRef<HTMLDivElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');
  const tooltipId = useId();
  
  // Внутренняя анимация прогресса для плавного перехода
  const [animatedValue, setAnimatedValue] = useState(value);
  const animationRef = useRef<number | null>(null);
  const prevValueRef = useRef(value);
  
  // Анимация прогресса при изменении value
  useEffect(() => {
    // Если noTransition или скачок больше 50% - мгновенное обновление
    if (noTransition || Math.abs(value - animatedValue) > 50) {
      setAnimatedValue(value);
      prevValueRef.current = value;
      return;
    }
    
    // Если значение не изменилось - ничего не делаем
    if (value === prevValueRef.current) return;
    
    // Отменяем предыдущую анимацию
    if (animationRef.current !== null) {
      cancelAnimationFrame(animationRef.current);
    }
    
    const startValue = animatedValue;
    const endValue = value;
    const duration = 400; // 400мс на анимацию
    const startTime = performance.now();
    
    const animate = (currentTime: number) => {
      const elapsed = currentTime - startTime;
      const progress = Math.min(elapsed / duration, 1);
      
      // Easing: ease-out
      const eased = 1 - Math.pow(1 - progress, 2);
      
      const newValue = startValue + (endValue - startValue) * eased;
      setAnimatedValue(newValue);
      
      if (progress < 1) {
        animationRef.current = requestAnimationFrame(animate);
      } else {
        setAnimatedValue(endValue);
        animationRef.current = null;
      }
    };
    
    animationRef.current = requestAnimationFrame(animate);
    prevValueRef.current = value;
    
    return () => {
      if (animationRef.current !== null) {
        cancelAnimationFrame(animationRef.current);
      }
    };
  }, [value, noTransition, animatedValue]);
  
  const clampedValue = Math.min(100, Math.max(0, animatedValue));
  const displayedValue = Math.round(clampedValue);
  
  // Определяем классы для прогресс-бара
  const progressClasses = useMemo(() => {
    const classes = [styles.miniProgressFill];
    
    if (noTransition) {
      classes.push(styles.noTransition);
    }
    
    // Для queued - пульсация
    if (status === 'queued') {
      classes.push(styles.progressQueued);
    } else if (indeterminate) {
      // Сине-фиолетовый градиент для генерации (Gemini-style)
      classes.push(styles.progressGenerating);
    } else if (status === 'processing') {
      classes.push(styles.progressAnimated);
    }
    
    if (status === 'completed') {
      classes.push(styles.progressCompleted);
    } else if (status === 'paused') {
      classes.push(styles.progressPaused);
    } else if (status === 'failed') {
      classes.push(styles.progressFailed);
    }
    
    return classes.join(' ');
  }, [indeterminate, status, noTransition]);

  // Текст статуса
  const displayStatusText = useMemo(() => {
    if (statusText) return statusText;
    
    switch (status) {
      case 'queued':
        return 'В очереди';
      case 'processing':
        // Показываем время только если оно валидно (> 1000ms)
        if (remainingTime && remainingTime > 1000) {
          return `Генерация... ${formatRemainingTime(remainingTime)}`;
        }
        return 'Генерация...';
      case 'paused':
        return 'На паузе';
      case 'completed':
        return 'Готово';
      case 'failed':
        return 'Ошибка';
      default:
        return '';
    }
  }, [status, statusText, remainingTime]);

  const calculatePosition = useCallback(() => {
    if (!containerRef.current || !tooltipRef.current) return;
    
    const triggerRect = containerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;
    
    // Позиционируем сверху по центру
    let top = triggerRect.top - tooltipRect.height - space;
    let left = triggerRect.left + (triggerRect.width - tooltipRect.width) / 2;
    
    // Проверяем границы экрана
    if (left < space) left = space;
    if (left + tooltipRect.width > window.innerWidth - space) {
      left = window.innerWidth - tooltipRect.width - space;
    }
    if (top < space) {
      // Если не помещается сверху, показываем снизу
      top = triggerRect.bottom + space;
    }
    if (top + tooltipRect.height > window.innerHeight - space) {
      top = triggerRect.top - tooltipRect.height - space;
    }
    
    setTooltipPos({ top, left });
  }, []);

  const handleMouseEnter = useCallback(() => {
    setShowTooltip(true);
  }, []);

  const handleMouseLeave = useCallback(() => {
    setShowTooltip(false);
  }, []);

  useLayoutEffect(() => {
    if (showTooltip) {
      calculatePosition();
    }
  }, [showTooltip, calculatePosition]);

  // Контент тултипа
  const renderedTooltipContent = (
    <div className={styles.progressTooltipContent}>
      {tooltipContent ?? (
        indeterminate
          ? <span>{displayStatusText || 'Обработка...'}</span>
          : <span>Прогресс: {Math.round(clampedValue)}%</span>
      )}
      {remainingTime && remainingTime > 1000 && status === 'processing' && (
        <span className={styles.progressTooltipTime}>
          Осталось: {formatRemainingTime(remainingTime)}
        </span>
      )}
    </div>
  );

  return (
    <div 
      ref={containerRef}
      className={`${styles.miniProgress} ${className}`}
      data-table-cell-tooltip-owner="true"
      onMouseEnter={handleMouseEnter}
      onMouseLeave={handleMouseLeave}
      onFocus={handleMouseEnter}
      onBlur={handleMouseLeave}
      tabIndex={0}
      role="progressbar"
      aria-label={ariaLabel ?? (displayStatusText || 'Прогресс обработки')}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={indeterminate ? undefined : displayedValue}
      aria-describedby={showTooltip && tooltipRoot ? tooltipId : undefined}
    >
      <div className={styles.miniProgressBar}>
        {indeterminate ? (
          <div className={progressClasses} />
        ) : (
          <div
            className={cspClassName(
              { width: `${displayedValue}%` },
              progressClasses,
            )}
          />
        )}
      </div>
      
      {showStatusText && displayStatusText && (
        <span className={styles.progressStatusText}>{displayStatusText}</span>
      )}
      
      {showValue && !indeterminate && (
        <span className={styles.passRateValue}>{displayedValue}%</span>
      )}
      
      {tooltipRoot && createPortal(
        <div
          id={tooltipId}
          ref={tooltipRef}
          className={cspClassName(
            { top: tooltipPos.top, left: tooltipPos.left },
            `${styles.progressTooltipPortal} ${showTooltip ? styles.visible : ''}`,
          )}
          role="tooltip"
        >
          {renderedTooltipContent}
        </div>,
        tooltipRoot
      )}
    </div>
  );
};

export default MiniProgress;
