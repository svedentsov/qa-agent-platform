import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type FC,
  type PointerEvent as ReactPointerEvent,
  type MouseEvent as ReactMouseEvent,
  type ReactNode,
} from 'react';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { ToggleHighlight } from '../atoms';
import styles from '../styles/ToggleGroup.module.css';

export interface ToggleGroupNavProps {
  /** ID активного пункта с соответствующим data-highlight-id, если он есть. */
  activeItemId?: string | null;
  /** Tablist, ToggleGroup или набор навигационных ссылок. */
  children: ReactNode;
  /** Доступное имя навигации и, при необходимости, внутреннего tablist. */
  ariaLabel?: string;
  /** Корневой семантический элемент. */
  as?: 'nav' | 'div';
  /** Роль контентной группы для ссылочной навигации без собственного tablist. */
  contentRole?: 'tablist';
  /** Визуальный вариант: секционная навигация или нейтральный overflow-контейнер. */
  variant?: 'underline' | 'plain';
  /** Внутренний стартовый отступ. Page соответствует платформенному gutter 16 px. */
  inset?: 'page' | 'none';
  /** Показывать движущийся индикатор активного пункта. */
  indicator?: boolean;
  /** Геометрия индикатора: весь пункт или только его содержимое. */
  indicatorMeasurement?: 'border-box' | 'content-box';
  /** Ключ сохраняет позицию индикатора между размонтированиями маршрутов. */
  indicatorCacheKey?: string;
  /** Дополнительный класс только для внешнего layout-контекста. */
  className?: string;
}

type DragSession = {
  pointerId: number;
  startX: number;
  startScrollLeft: number;
  moved: boolean;
};

const EDGE_EFFECT_CLEARANCE_PX = 28;
const NEIGHBOR_PEEK_PX = 32;

const escapeAttributeValue = (value: string): string => (
  value.replace(/\\/g, '\\\\').replace(/"/g, '\\"')
);

/**
 * Организм: горизонтальная навигация ToggleGroup.
 *
 * Объединяет атомарный скользящий индикатор с overflow-поведением: тенями
 * доступного продолжения, колесом, drag-scroll и автопрокруткой активного
 * пункта. Визуальная геометрия живёт в общей toggle-group системе, а страницы
 * задают только данные и собственный layout-класс.
 */
export const ToggleGroupNav: FC<ToggleGroupNavProps> = ({
  activeItemId,
  children,
  ariaLabel,
  as = 'nav',
  contentRole,
  variant = 'underline',
  inset = 'page',
  indicator = variant === 'underline',
  indicatorMeasurement = 'content-box',
  indicatorCacheKey,
  className,
}) => {
  const scrollerRef = useRef<HTMLDivElement>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const dragSessionRef = useRef<DragSession | null>(null);
  const didDragRef = useRef(false);
  const hasPositionedActiveItemRef = useRef(false);
  const [overflow, setOverflow] = useState({ start: false, end: false });

  const highlightStyle = useSlidingHighlight(
    contentRef,
    indicator ? activeItemId ?? null : null,
    {
      direction: 'horizontal',
      cacheKey: indicatorCacheKey,
      animateFromCachedPosition: true,
      measurement: indicatorMeasurement,
    },
    [variant, inset, indicatorMeasurement],
  );

  const updateOverflow = useCallback(() => {
    const scroller = scrollerRef.current;
    if (!scroller) return;
    const maximumScrollLeft = Math.max(0, scroller.scrollWidth - scroller.clientWidth);
    const nextOverflow = {
      start: scroller.scrollLeft > 1,
      end: maximumScrollLeft - scroller.scrollLeft > 1,
    };
    setOverflow((current) => (
      current.start === nextOverflow.start && current.end === nextOverflow.end
        ? current
        : nextOverflow
    ));
  }, []);

  const scrollActiveItemIntoView = useCallback((behavior: ScrollBehavior) => {
    if (!activeItemId) return undefined;

    const run = window.requestAnimationFrame(() => {
      const scroller = scrollerRef.current;
      const content = contentRef.current;
      if (!scroller || !content || scroller.clientWidth <= 0) return;
      const activeItem = content.querySelector<HTMLElement>(
        `[data-highlight-id="${escapeAttributeValue(activeItemId)}"]`,
      );
      if (!activeItem) return;

      let itemStart = activeItem.offsetLeft;
      let offsetParent = activeItem.offsetParent as HTMLElement | null;
      while (offsetParent && offsetParent !== content) {
        itemStart += offsetParent.offsetLeft;
        offsetParent = offsetParent.offsetParent as HTMLElement | null;
      }
      const itemEnd = itemStart + activeItem.offsetWidth;
      const highlightItems = Array.from(
        content.querySelectorAll<HTMLElement>('[data-highlight-id]'),
      );
      const activeItemIndex = highlightItems.indexOf(activeItem);
      const measureItemStart = (item: HTMLElement): number => {
        let start = item.offsetLeft;
        let parent = item.offsetParent as HTMLElement | null;
        while (parent && parent !== content) {
          start += parent.offsetLeft;
          parent = parent.offsetParent as HTMLElement | null;
        }
        return start;
      };
      const maximumScrollLeft = Math.max(0, scroller.scrollWidth - scroller.clientWidth);
      let nextScrollLeft = scroller.scrollLeft;

      if (activeItemIndex === 0) {
        nextScrollLeft = 0;
      } else if (activeItemIndex === highlightItems.length - 1) {
        nextScrollLeft = maximumScrollLeft;
      } else if (activeItemIndex > 0) {
        const previousItem = highlightItems[activeItemIndex - 1];
        const nextItem = highlightItems[activeItemIndex + 1];
        const previousItemEnd = measureItemStart(previousItem) + previousItem.offsetWidth;
        const nextItemStart = measureItemStart(nextItem);
        const minimumScrollLeft = Math.max(
          0,
          itemEnd + EDGE_EFFECT_CLEARANCE_PX - scroller.clientWidth,
          nextItemStart + NEIGHBOR_PEEK_PX - scroller.clientWidth,
        );
        const maximumComfortableScrollLeft = Math.min(
          maximumScrollLeft,
          itemStart - EDGE_EFFECT_CLEARANCE_PX,
          previousItemEnd - NEIGHBOR_PEEK_PX,
        );

        if (minimumScrollLeft <= maximumComfortableScrollLeft) {
          nextScrollLeft = Math.min(
            maximumComfortableScrollLeft,
            Math.max(minimumScrollLeft, scroller.scrollLeft),
          );
        } else {
          nextScrollLeft = itemStart - (scroller.clientWidth - activeItem.offsetWidth) / 2;
        }
      } else if (itemStart - EDGE_EFFECT_CLEARANCE_PX < scroller.scrollLeft) {
        nextScrollLeft = itemStart - EDGE_EFFECT_CLEARANCE_PX;
      } else if (
        itemEnd + EDGE_EFFECT_CLEARANCE_PX
        > scroller.scrollLeft + scroller.clientWidth
      ) {
        nextScrollLeft = itemEnd + EDGE_EFFECT_CLEARANCE_PX - scroller.clientWidth;
      }

      const boundedScrollLeft = Math.min(maximumScrollLeft, Math.max(0, nextScrollLeft));
      if (Math.abs(boundedScrollLeft - scroller.scrollLeft) <= 1) {
        updateOverflow();
        return;
      }

      const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
      const resolvedBehavior = reducedMotion ? 'auto' : behavior;
      if (typeof scroller.scrollTo === 'function') {
        scroller.scrollTo({ left: boundedScrollLeft, behavior: resolvedBehavior });
      } else {
        scroller.scrollLeft = boundedScrollLeft;
      }
      updateOverflow();
    });

    return () => window.cancelAnimationFrame(run);
  }, [activeItemId, updateOverflow]);

  useEffect(() => {
    const behavior = hasPositionedActiveItemRef.current ? 'smooth' : 'auto';
    hasPositionedActiveItemRef.current = true;
    return scrollActiveItemIntoView(behavior);
  }, [scrollActiveItemIntoView]);

  useEffect(() => {
    const scroller = scrollerRef.current;
    const content = contentRef.current;
    if (!scroller) return undefined;

    const handleWheel = (event: WheelEvent) => {
      if (event.ctrlKey || event.metaKey) return;
      const maximumScrollLeft = Math.max(0, scroller.scrollWidth - scroller.clientWidth);
      if (maximumScrollLeft <= 1) return;
      const unit = event.deltaMode === 1
        ? 16
        : event.deltaMode === 2
          ? scroller.clientWidth
          : 1;
      const dominantDelta = Math.abs(event.deltaX) > Math.abs(event.deltaY)
        ? event.deltaX
        : event.deltaY;
      if (Math.abs(dominantDelta) <= 1) return;
      const nextScrollLeft = Math.min(
        maximumScrollLeft,
        Math.max(0, scroller.scrollLeft + dominantDelta * unit),
      );
      // While the nav can move, an ordinary vertical mouse wheel scrolls its
      // horizontal overflow. At either edge we deliberately do not cancel the
      // event, so the surrounding page can continue scrolling naturally.
      if (Math.abs(nextScrollLeft - scroller.scrollLeft) <= 1) return;
      event.preventDefault();
      scroller.scrollLeft = nextScrollLeft;
      updateOverflow();
    };

    const handleResize = () => {
      updateOverflow();
      scrollActiveItemIntoView('auto');
    };

    const resizeObserver = typeof ResizeObserver === 'function'
      ? new ResizeObserver(handleResize)
      : null;
    resizeObserver?.observe(scroller);
    if (content) resizeObserver?.observe(content);

    updateOverflow();
    scroller.addEventListener('scroll', updateOverflow, { passive: true });
    scroller.addEventListener('wheel', handleWheel, { passive: false });
    window.addEventListener('resize', handleResize);

    return () => {
      resizeObserver?.disconnect();
      scroller.removeEventListener('scroll', updateOverflow);
      scroller.removeEventListener('wheel', handleWheel);
      window.removeEventListener('resize', handleResize);
    };
  }, [scrollActiveItemIntoView, updateOverflow]);

  const handlePointerDown = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (event.button !== 0 || event.pointerType === 'touch') return;
    didDragRef.current = false;
    dragSessionRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startScrollLeft: event.currentTarget.scrollLeft,
      moved: false,
    };
  };

  const handlePointerMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    const session = dragSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    const delta = event.clientX - session.startX;
    if (!session.moved && Math.abs(delta) < 8) return;
    if (!session.moved) {
      session.moved = true;
      event.currentTarget.setPointerCapture?.(event.pointerId);
    }
    event.preventDefault();
    event.currentTarget.dataset.dragging = 'true';
    event.currentTarget.scrollLeft = session.startScrollLeft - delta;
    updateOverflow();
  };

  const finishDrag = (event: ReactPointerEvent<HTMLDivElement>, cancelled: boolean) => {
    const session = dragSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    dragSessionRef.current = null;
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture?.(event.pointerId);
    }
    delete event.currentTarget.dataset.dragging;
    didDragRef.current = !cancelled && session.moved;
    if (didDragRef.current) {
      event.preventDefault();
      window.setTimeout(() => {
        didDragRef.current = false;
      }, 0);
    }
  };

  const handleClickCapture = (event: ReactMouseEvent<HTMLDivElement>) => {
    if (!didDragRef.current) return;
    event.preventDefault();
    event.stopPropagation();
    didDragRef.current = false;
  };

  const Root = as;
  const rootClassName = [
    styles.toggleGroupNav,
    variant === 'underline' ? styles.toggleGroupNavUnderline : styles.toggleGroupNavPlain,
    inset === 'page' ? styles.toggleGroupNavInsetPage : styles.toggleGroupNavInsetNone,
    className,
  ].filter(Boolean).join(' ');

  return (
    <Root
      className={rootClassName}
      aria-label={as === 'nav' ? ariaLabel : undefined}
      data-toggle-group-nav="true"
      data-overflow-start={overflow.start || undefined}
      data-overflow-end={overflow.end || undefined}
    >
      <div
        ref={scrollerRef}
        className={styles.toggleGroupNavScroller}
        data-toggle-group-nav-scroller="true"
        onClickCapture={handleClickCapture}
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={(event) => finishDrag(event, false)}
        onPointerCancel={(event) => finishDrag(event, true)}
      >
        <div
          ref={contentRef}
          className={styles.toggleGroupNavContent}
          data-toggle-group-nav-content="true"
          role={contentRole}
          aria-label={contentRole ? ariaLabel : undefined}
        >
          {children}
          {indicator && (
            <ToggleHighlight
              className={styles.toggleGroupNavIndicator}
              style={highlightStyle}
            />
          )}
        </div>
      </div>
    </Root>
  );
};

export default ToggleGroupNav;
