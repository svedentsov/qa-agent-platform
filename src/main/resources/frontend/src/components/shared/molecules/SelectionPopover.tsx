import { forwardRef, HTMLAttributes, ReactNode } from 'react';
import styles from './SelectionPopover.module.css';

export type SelectionPopoverAlign = 'start' | 'end';
export type SelectionPopoverSize = 'sm' | 'md';

export interface SelectionPopoverProps extends HTMLAttributes<HTMLDivElement> {
    align?: SelectionPopoverAlign;
    children: ReactNode;
    size?: SelectionPopoverSize;
}

const alignClass: Record<SelectionPopoverAlign, string> = {
    start: styles.alignStart,
    end: styles.alignEnd,
};

const sizeClass: Record<SelectionPopoverSize, string> = {
    sm: styles.sizeSm,
    md: styles.sizeMd,
};

export const selectionPopoverStyles = styles;

export const SelectionPopover = forwardRef<HTMLDivElement, SelectionPopoverProps>(({
    align = 'start',
    children,
    className,
    size = 'sm',
    ...rest
}, ref) => (
    <div
        ref={ref}
        className={[styles.popover, alignClass[align], sizeClass[size], className].filter(Boolean).join(' ')}
        {...rest}
    >
        {children}
    </div>
));

SelectionPopover.displayName = 'SelectionPopover';
