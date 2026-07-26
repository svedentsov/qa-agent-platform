import React, { forwardRef } from 'react';
import styles from './StorybookScrollArea.module.css';

interface StorybookScrollAreaProps
  extends Omit<React.HTMLAttributes<HTMLDivElement>, 'className'> {
  className?: string;
  rootClassName?: string;
  showHorizontalScrollbar?: boolean;
}

/**
 * Mirrors the ScrollArea used by the Storybook manager in the Fluent UI docs.
 * The forwarded ref intentionally targets the native scrolling viewport.
 */
export const StorybookScrollArea = forwardRef<HTMLDivElement, StorybookScrollAreaProps>(({
  children,
  className = '',
  rootClassName = '',
  showHorizontalScrollbar = false,
  ...viewportProps
}, forwardedRef) => (
  <div
    className={`${styles.root} ${rootClassName}`}
    data-storybook-scroll-area="true"
    data-scrollbar-orientation={showHorizontalScrollbar ? 'both' : 'vertical'}
  >
    <div
      ref={forwardedRef}
      className={`${styles.viewport} ${className}`}
      {...viewportProps}
    >
      {children}
    </div>
  </div>
));

StorybookScrollArea.displayName = 'StorybookScrollArea';
