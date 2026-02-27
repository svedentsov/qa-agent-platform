import React from 'react';
import { ChevronDown, ChevronUp } from 'lucide-react';
import styles from './CollapsibleSection.module.css';

export interface CollapsibleSectionProps {
  /** Заголовок */
  title: string;
  /** Иконка */
  icon?: React.ReactNode;
  /** Открыт ли раздел */
  isOpen?: boolean;
  /** Колбэк при изменении состояния */
  onToggle?: () => void;
  /** Дети */
  children: React.ReactNode;
}

/**
 * Молекула CollapsibleSection - сворачиваемый раздел
 */
export const CollapsibleSection: React.FC<CollapsibleSectionProps> = ({
  title,
  icon,
  isOpen = false,
  onToggle,
  children,
}) => {
  return (
    <div className={styles.section}>
      <button
        className={styles.toggle}
        onClick={onToggle}
        type="button"
        aria-expanded={isOpen}
      >
        {icon && <span className={styles.icon}>{icon}</span>}
        <span className={styles.title}>{title}</span>
        <span className={styles.chevron}>
          {isOpen ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
        </span>
      </button>
      {isOpen && <div className={styles.content}>{children}</div>}
    </div>
  );
};

export default CollapsibleSection;