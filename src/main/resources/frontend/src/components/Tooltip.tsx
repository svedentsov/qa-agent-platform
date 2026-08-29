import React, {
  FC,
  ReactNode,
  useState,
  useRef,
  useLayoutEffect,
  useCallback,
  useId,
} from 'react';
import { createPortal } from 'react-dom';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './Tooltip.module.css';

export interface TooltipProps {
  children: ReactNode;
  content: ReactNode;
  id?: string;
  position?: 'top' | 'bottom' | 'left' | 'right';
  disabled?: boolean;
  contentClassName?: string;
  inline?: boolean;
  triggerClassName?: string;
  /** Show the tooltip when a descendant receives keyboard focus. */
  showOnFocus?: boolean;
  /** Hide the tooltip after activating its trigger until the pointer leaves. */
  dismissOnClick?: boolean;
}

export const Tooltip: FC<TooltipProps> = ({
  children,
  content,
  id,
  position = 'top',
  disabled = false,
  contentClassName,
  inline = false,
  triggerClassName,
  showOnFocus = true,
  dismissOnClick = false,
}) => {
  const [isVisible, setIsVisible] = useState(false);
  const [pos, setPos] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const clickSuppressedRef = useRef(false);
  const reactId = useId();
  const tooltipId = id ?? `tooltip-${reactId}`;
  const tooltipRoot = typeof document === 'undefined' ? null : document.getElementById('tooltip-root');

  const handleMouseEnter = () => {
    if (!clickSuppressedRef.current) setIsVisible(true);
  };
  const handleMouseLeave = () => {
    clickSuppressedRef.current = false;
    if (
      !showOnFocus
      || !triggerRef.current?.contains(document.activeElement)
    ) setIsVisible(false);
  };
  const handleFocus = () => {
    if (showOnFocus && !clickSuppressedRef.current) setIsVisible(true);
  };
  const handleBlur = (event: React.FocusEvent<HTMLElement>) => {
    if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setIsVisible(false);
  };
  const handleKeyDown = (event: React.KeyboardEvent<HTMLElement>) => {
    if (event.key === 'Escape') setIsVisible(false);
  };
  const handleClickCapture = () => {
    if (!dismissOnClick) return;
    clickSuppressedRef.current = true;
    setIsVisible(false);
  };

  const calculatePosition = useCallback(() => {
    if (!triggerRef.current || !tooltipRef.current) return;
    const triggerRect = triggerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;
    let newPos = { top: 0, left: 0 };
    switch (position) {
      case 'bottom':
        newPos = { top: triggerRect.bottom + space, left: triggerRect.left + (triggerRect.width - tooltipRect.width) / 2 };
        break;
      case 'left':
        newPos = { top: triggerRect.top + (triggerRect.height - tooltipRect.height) / 2, left: triggerRect.left - tooltipRect.width - space };
        break;
      case 'right':
        newPos = { top: triggerRect.top + (triggerRect.height - tooltipRect.height) / 2, left: triggerRect.right + space };
        break;
      default:
        newPos = { top: triggerRect.top - tooltipRect.height - space, left: triggerRect.left + (triggerRect.width - tooltipRect.width) / 2 };
        break;
    }
    if (newPos.top < space) newPos.top = triggerRect.bottom + space;
    if (newPos.top + tooltipRect.height > window.innerHeight - space) {
      newPos.top = triggerRect.top - tooltipRect.height - space;
    }
    const maxLeft = Math.max(space, window.innerWidth - tooltipRect.width - space);
    const maxTop = Math.max(space, window.innerHeight - tooltipRect.height - space);
    newPos.left = Math.min(Math.max(space, newPos.left), maxLeft);
    newPos.top = Math.min(Math.max(space, newPos.top), maxTop);
    setPos(newPos);
  }, [position]);

  useLayoutEffect(() => {
    if (!isVisible || disabled) return undefined;
    calculatePosition();

    const observer = new ResizeObserver(calculatePosition);
    if (triggerRef.current) observer.observe(triggerRef.current);
    if (tooltipRef.current) observer.observe(tooltipRef.current);
    window.addEventListener('resize', calculatePosition);
    window.addEventListener('scroll', calculatePosition, true);

    return () => {
      observer.disconnect();
      window.removeEventListener('resize', calculatePosition);
      window.removeEventListener('scroll', calculatePosition, true);
    };
  }, [calculatePosition, disabled, isVisible]);

  useLayoutEffect(() => {
    if (!isVisible || disabled) return undefined;
    const triggerRoot = triggerRef.current;
    if (!triggerRoot) return undefined;

    const activeElement = document.activeElement instanceof HTMLElement
      && triggerRoot.contains(document.activeElement)
      ? document.activeElement
      : null;
    const describedElement = activeElement ?? triggerRoot.querySelector<HTMLElement>([
      'button:not([disabled])',
      '[href]',
      'input:not([disabled])',
      'select:not([disabled])',
      'textarea:not([disabled])',
      '[tabindex]:not([tabindex="-1"])',
    ].join(','));
    if (!describedElement) return undefined;

    const previousValue = describedElement.getAttribute('aria-describedby');
    const describedBy = new Set((previousValue ?? '').split(/\s+/).filter(Boolean));
    describedBy.add(tooltipId);
    describedElement.setAttribute('aria-describedby', Array.from(describedBy).join(' '));

    return () => {
      if (previousValue === null) describedElement.removeAttribute('aria-describedby');
      else describedElement.setAttribute('aria-describedby', previousValue);
    };
  }, [disabled, isVisible, tooltipId]);

  if (!tooltipRoot || disabled) return <>{children}</>;

  const tooltip = createPortal(
    <div
      id={tooltipId}
      ref={tooltipRef}
      className={cspClassName(
        { top: pos.top, left: pos.left },
        [styles.tooltipContent, contentClassName, isVisible ? styles.visible : '']
          .filter(Boolean)
          .join(' '),
      )}
      data-position={position}
      role="tooltip"
      aria-hidden={!isVisible}
    >
      {content}
    </div>,
    tooltipRoot,
  );
  const triggerProps = {
    className: [styles.tooltipContainer, triggerClassName].filter(Boolean).join(' '),
    onMouseEnter: handleMouseEnter,
    onMouseLeave: handleMouseLeave,
    onFocus: handleFocus,
    onBlur: handleBlur,
    onKeyDown: handleKeyDown,
    onClickCapture: handleClickCapture,
  };
  const setTriggerRef = (node: HTMLElement | null) => {
    triggerRef.current = node;
  };

  if (inline) {
    return (
      <span ref={setTriggerRef} {...triggerProps}>
        {children}
        {tooltip}
      </span>
    );
  }

  return (
    <div
      ref={setTriggerRef}
      {...triggerProps}
    >
      {children}
      {tooltip}
    </div>
  );
};
