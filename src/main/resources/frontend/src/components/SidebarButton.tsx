import React, { FC, ReactNode } from 'react';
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
 * @param {SidebarButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const SidebarButton: FC<SidebarButtonProps> = ({ icon, label, isActive, isCollapsed, ...props }) => {
  return (
    <button
      className={`${styles.button} ${isActive ? styles.active : ''}`}
      aria-label={label}
      aria-current={isActive ? 'page' : undefined}
      {...props}
    >
      <span className={styles.icon}>{icon}</span>
      <span className={styles.label}>{label}</span>
    </button>
  );
};
