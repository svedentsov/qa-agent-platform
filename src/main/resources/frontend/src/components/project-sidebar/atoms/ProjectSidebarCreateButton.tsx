import type { FC } from 'react';
import { Loader2, Plus } from 'lucide-react';
import { Tooltip } from '../../Tooltip';
import styles from '../styles/ProjectSidebar.module.css';

interface ProjectSidebarCreateButtonProps {
  label: string;
  isLoading?: boolean;
  onClick?: () => void;
}

export const ProjectSidebarCreateButton: FC<ProjectSidebarCreateButtonProps> = ({
  label,
  isLoading = false,
  onClick,
}) => (
  <Tooltip content={label} position="bottom">
    <button
      type="button"
      onClick={onClick}
      className={styles.addButton}
      aria-label={label}
      disabled={isLoading}
      data-button-height="auto"
    >
      {isLoading ? (
        <Loader2 size={20} className={styles.spinner} aria-hidden="true" />
      ) : (
        <Plus size={20} strokeWidth={2.5} aria-hidden="true" />
      )}
    </button>
  </Tooltip>
);
