import React, { forwardRef } from 'react';
import styles from './StorybookScrollArea.module.css';

interface StorybookScrollAreaProps
  extends Omit<React.HTMLAttributes<HTMLDivElement>, 'className'> {
  className?: string;
  rootClassName?: string;
  showHorizontalScrollbar?: boolean;
  showHorizontalOverflowShadows?: boolean;
  footer?: React.ReactNode;
}

/**
 * Mirrors the compact ScrollArea used by the platform Storybook shell.
 * The forwarded ref intentionally targets the native scrolling viewport.
 */
export const StorybookScrollArea = forwardRef<HTMLDivElement, StorybookScrollAreaProps>(({
  children,
  className = '',
  rootClassName = '',
  showHorizontalScrollbar = false,
  showHorizontalOverflowShadows = false,
  footer,
  ...viewportProps
}, forwardedRef) => {
  const hasFooter = footer !== undefined && footer !== null;
  return (
    <div
      className={`${styles.root} ${hasFooter ? styles.rootWithFooter : ''} ${rootClassName}`}
      data-storybook-scroll-area="true"
      data-scrollbar-orientation={showHorizontalScrollbar ? 'both' : 'vertical'}
      data-scroll-area-has-footer={hasFooter ? 'true' : undefined}
    >
      <div
        ref={forwardedRef}
        className={`${styles.viewport} ${className}`}
        {...viewportProps}
        data-native-scrollbar-appearance="compact"
      >
        {children}
      </div>
      {showHorizontalOverflowShadows ? (
        <>
          <span
            className={`${styles.horizontalShadow} ${styles.horizontalShadowLeft}`}
            data-scroll-shadow="left"
            aria-hidden="true"
          />
          <span
            className={`${styles.horizontalShadow} ${styles.horizontalShadowRight}`}
            data-scroll-shadow="right"
            aria-hidden="true"
          />
        </>
      ) : null}
      {footer}
    </div>
  );
});

StorybookScrollArea.displayName = 'StorybookScrollArea';
