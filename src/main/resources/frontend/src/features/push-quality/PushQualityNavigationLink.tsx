import type {
  AnchorHTMLAttributes,
  MouseEvent,
  MouseEventHandler,
  ReactNode,
} from 'react';
import { forwardRef } from 'react';

type Props = Omit<AnchorHTMLAttributes<HTMLAnchorElement>, 'href' | 'onClick'> & {
  href: string;
  children: ReactNode;
  onNavigate?: () => void;
  onClick?: MouseEventHandler<HTMLAnchorElement>;
};

/**
 * Keeps client-side navigation for an ordinary left click while preserving
 * the browser's native link behavior for middle/Ctrl/Shift clicks.
 */
export const PushQualityNavigationLink = forwardRef<HTMLAnchorElement, Props>(({
  href,
  onNavigate,
  children,
  onClick,
  onAuxClick,
  ...anchorProps
}, ref) => {
  const handleClick = (event: MouseEvent<HTMLAnchorElement>) => {
    event.stopPropagation();
    onClick?.(event);
    if (event.defaultPrevented) return;
    if (
      !onNavigate
      || event.button !== 0
      || event.metaKey
      || event.ctrlKey
      || event.shiftKey
      || event.altKey
    ) return;

    event.preventDefault();
    onNavigate();
  };

  return (
    <a
      {...anchorProps}
      ref={ref}
      href={href}
      onClick={handleClick}
      onAuxClick={(event) => {
        event.stopPropagation();
        onAuxClick?.(event);
      }}
    >
      {children}
    </a>
  );
});

PushQualityNavigationLink.displayName = 'PushQualityNavigationLink';
