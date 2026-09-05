import { useContext, type HTMLAttributes, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { DetailsDrawerActionBarPortalContext } from './DetailsDrawerActionBarPortalContext';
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
}: DetailsDrawerActionBarProps) => {
  const portalTarget = useContext(DetailsDrawerActionBarPortalContext);
  const portaled = Boolean(portalTarget);
  const actionBar = (
    <footer
      {...props}
      className={`${styles.actionBar} ${className}`.trim()}
      data-align={align}
      data-sticky={portaled ? undefined : sticky}
      data-edge-to-edge={portaled ? undefined : edgeToEdge}
      data-portaled={portaled || undefined}
      data-details-drawer-action-bar="true"
    >
      {children}
    </footer>
  );

  if (portalTarget === null) return null;
  return portalTarget ? createPortal(actionBar, portalTarget) : actionBar;
};
