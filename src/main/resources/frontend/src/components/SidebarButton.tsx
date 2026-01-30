import React, { FC, ReactNode } from 'react';
import styles from './SidebarButton.module.css';

interface SidebarButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  icon: ReactNode;
  label: string;
  isActive?: boolean;
}

export const SidebarButton: FC<SidebarButtonProps> = ({ icon, label, isActive, ...props }) => {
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
