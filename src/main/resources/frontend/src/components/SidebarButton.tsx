import React, { FC, ReactNode, useRef } from 'react';
import { useSuperellipse } from '../hooks/useSuperellipse';
import containerStyles from './SuperellipseContainer.module.css';
import styles from './SidebarButton.module.css';

/**
 * @interface SidebarButtonProps
 * @description Пропсы для универсальной кнопки в боковой панели.
 */
interface SidebarButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** @param {ReactNode} icon - Иконка для отображения. */
  icon: ReactNode;
  /** @param {string} label - Текстовая метка. */
  label: string;
  /** @param {boolean} isActive - Флаг, является ли кнопка активной. */
  isActive?: boolean;
  /** @param {boolean} isCollapsed - Флаг, свернута ли боковая панель. */
  isCollapsed: boolean;
}

/**
 * Атомарный, переиспользуемый компонент для всех интерактивных элементов в боковой панели.
 * Инкапсулирует общие стили, поведение при сворачивании и ARIA-атрибуты.
 * Форма скругления управляется хуком `useSuperellipse`.
 * @param {SidebarButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const SidebarButton: FC<SidebarButtonProps> = ({ icon, label, isActive, isCollapsed, ...props }) => {
  const buttonRef = useRef<HTMLButtonElement>(null);
  useSuperellipse(buttonRef);

  return (
    <button
      ref={buttonRef}
      className={`${styles.button} ${containerStyles.container} ${isActive ? styles.active : ''}`}
      aria-label={label}
      aria-current={isActive ? 'page' : undefined}
      {...props}
    >
      <span className={styles.icon}>{icon}</span>
      <span className={styles.label}>{label}</span>
    </button>
  );
};
