import * as ScrollAreaPrimitive from '@radix-ui/react-scroll-area';
import React, { forwardRef } from 'react';
import styles from './StorybookScrollArea.module.css';

const STORYBOOK_SCROLL_HIDE_DELAY_MS = 600;

interface StorybookScrollAreaProps
  extends Omit<React.ComponentPropsWithoutRef<typeof ScrollAreaPrimitive.Viewport>, 'className'> {
  className?: string;
  rootClassName?: string;
}

/**
 * Mirrors the ScrollArea used by the Storybook manager in the Fluent UI docs.
 * The forwarded ref intentionally targets the native scrolling viewport.
 */
export const StorybookScrollArea = forwardRef<HTMLDivElement, StorybookScrollAreaProps>(({
  children,
  className = '',
  rootClassName = '',
  ...viewportProps
}, forwardedRef) => (
  <ScrollAreaPrimitive.Root
    className={`${styles.root} ${rootClassName}`}
    type="hover"
    scrollHideDelay={STORYBOOK_SCROLL_HIDE_DELAY_MS}
    data-storybook-scroll-area="true"
  >
    <ScrollAreaPrimitive.Viewport
      ref={forwardedRef}
      className={`${styles.viewport} ${className}`}
      {...viewportProps}
    >
      {children}
    </ScrollAreaPrimitive.Viewport>
    <ScrollAreaPrimitive.Scrollbar
      className={styles.scrollbar}
      orientation="vertical"
      data-storybook-scrollbar="vertical"
    >
      <ScrollAreaPrimitive.Thumb
        className={styles.thumb}
        data-storybook-scroll-thumb="true"
      />
    </ScrollAreaPrimitive.Scrollbar>
  </ScrollAreaPrimitive.Root>
));

StorybookScrollArea.displayName = 'StorybookScrollArea';
