import React from 'react';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from '../styles/Table.module.css';

export interface SelectionRectProps {
  /** Координаты и размеры прямоугольника */
  rect: {
    left: number;
    top: number;
    width: number;
    height: number;
  } | null;
  /** Флаг активного выделения */
  isActive?: boolean;
  /** Флаг, что было перетаскивание */
  hasDragged?: boolean;
}

/**
 * Атом для отображения прямоугольника выделения при drag selection
 */
export const SelectionRect: React.FC<SelectionRectProps> = ({
  rect,
  isActive = false,
  hasDragged = false,
}) => {
  if (!isActive || !hasDragged || !rect || (rect.width <= 5 && rect.height <= 5)) {
    return null;
  }

  return (
    <div
      aria-hidden="true"
      className={cspClassName({
        transform: `translate3d(${rect.left}px, ${rect.top}px, 0)`,
        width: rect.width,
        height: rect.height,
      }, styles.selectionRect)}
    />
  );
};
