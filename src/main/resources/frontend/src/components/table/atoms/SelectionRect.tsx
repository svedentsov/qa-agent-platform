import React from 'react';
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
  if (!isActive || !hasDragged || !rect) {
    return null;
  }

  return (
    <div
      className={styles.selectionRect}
      style={{
        left: rect.left,
        top: rect.top,
        width: rect.width,
        height: rect.height,
      }}
    />
  );
};