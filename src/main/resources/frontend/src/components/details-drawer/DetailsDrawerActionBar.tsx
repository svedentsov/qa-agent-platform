import type { HTMLAttributes, ReactNode } from 'react';
import styles from './DetailsDrawer.module.css';

export type DetailsDrawerActionAlignment = 'start' | 'end' | 'space-between';

export interface DetailsDrawerActionBarProps extends Omit<
  HTMLAttributes<HTMLElement>,
  'children'
> {
  children: ReactNode;
  align?: DetailsDrawerActionAlignment;
  sticky?: boolean;
  edgeToEdge?: boolean;
}

/** Molecule: shared action footer for forms rendered inside a DetailsDrawer. */
export const DetailsDrawerActionBar = ({
  children,
  align = 'end',
  sticky = true,
  edgeToEdge = true,
  className = '',
  ...props
}: DetailsDrawerActionBarProps) => (
  <footer
    {...props}
    className={`${styles.actionBar} ${className}`.trim()}
    data-align={align}
    data-sticky={sticky}
    data-edge-to-edge={edgeToEdge}
    data-details-drawer-action-bar="true"
  >
    {children}
  </footer>
);

