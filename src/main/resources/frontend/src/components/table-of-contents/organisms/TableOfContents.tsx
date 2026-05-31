import { useCallback, useLayoutEffect, useRef, useState } from 'react';
import type { FC } from 'react';
import { TableOfContentsList } from '../molecules';
import styles from '../styles/TableOfContents.module.css';
import type {
  TableOfContentsIndicatorStyle,
  TableOfContentsItem,
  TableOfContentsItemSelectHandler,
} from '../types';

const DEFAULT_ACTIVE_SCROLL_MARGIN = 24;
const DEFAULT_INDICATOR_HEIGHT = 20;

export interface TableOfContentsProps {
  items: TableOfContentsItem[];
  activeItemId?: string | null;
  ariaLabel?: string;
  className?: string;
  activeScrollMargin?: number;
  onItemSelect?: TableOfContentsItemSelectHandler;
}

const getLinkTop = (nav: HTMLElement, link: HTMLElement): number => (
  link.getBoundingClientRect().top - nav.getBoundingClientRect().top + nav.scrollTop
);

export const TableOfContents: FC<TableOfContentsProps> = ({
  items,
  activeItemId,
  ariaLabel = 'Table of contents',
  className = '',
  activeScrollMargin = DEFAULT_ACTIVE_SCROLL_MARGIN,
  onItemSelect,
}) => {
  const navRef = useRef<HTMLElement | null>(null);
  const itemRefs = useRef<Record<string, HTMLAnchorElement | null>>({});
  const [indicatorStyle, setIndicatorStyle] = useState<TableOfContentsIndicatorStyle>({
    height: DEFAULT_INDICATOR_HEIGHT,
    top: 0,
  });

  const registerItemRef = useCallback((itemId: string, element: HTMLAnchorElement | null) => {
    itemRefs.current[itemId] = element;
  }, []);

  const scrollActiveItemIntoView = useCallback((itemId: string) => {
    const scrollItem = () => {
      const nav = navRef.current;
      const activeLink = itemRefs.current[itemId];
      if (!nav || !activeLink || nav.clientHeight === 0) {
        return;
      }

      const activeTop = getLinkTop(nav, activeLink);
      const activeBottom = activeTop + activeLink.offsetHeight;
      const visibleTop = nav.scrollTop;
      const visibleBottom = visibleTop + nav.clientHeight;

      if (activeTop < visibleTop + activeScrollMargin) {
        nav.scrollTo({
          behavior: 'auto',
          top: Math.max(activeTop - activeScrollMargin, 0),
        });
      } else if (activeBottom > visibleBottom - activeScrollMargin) {
        nav.scrollTo({
          behavior: 'auto',
          top: activeBottom - nav.clientHeight + activeScrollMargin,
        });
      }
    };

    scrollItem();
    window.requestAnimationFrame(scrollItem);
  }, [activeScrollMargin]);

  useLayoutEffect(() => {
    if (!activeItemId) {
      return;
    }

    const activeLink = itemRefs.current[activeItemId];
    const nav = navRef.current;
    if (!activeLink || !nav) {
      return;
    }

    scrollActiveItemIntoView(activeItemId);

    setIndicatorStyle({
      height: Math.max(activeLink.offsetHeight, DEFAULT_INDICATOR_HEIGHT),
      top: getLinkTop(nav, activeLink),
    });
  }, [activeItemId, items, scrollActiveItemIntoView]);

  if (items.length === 0) {
    return null;
  }

  return (
    <aside className={`${styles.root} ${className}`} aria-label={ariaLabel}>
      <nav className={styles.nav} ref={navRef}>
        <div
          className={styles.indicator}
          aria-hidden="true"
          style={{
            height: indicatorStyle.height,
            transform: `translateY(${indicatorStyle.top}px)`,
          }}
        />
        <TableOfContentsList
          items={items}
          activeItemId={activeItemId}
          onItemSelect={onItemSelect}
          registerItemRef={registerItemRef}
        />
      </nav>
    </aside>
  );
};
