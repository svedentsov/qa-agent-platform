import { PanelLeft } from 'lucide-react';
import { Tooltip } from '../Tooltip';
import { useSidebarLayout } from './SidebarLayoutShell';
import styles from './SidebarToggleButton.module.css';

export interface SidebarToggleButtonProps {
  sidebarLabel?: string;
  className?: string;
}

export const SidebarToggleButton = ({
  sidebarLabel = 'боковую панель',
  className = '',
}: SidebarToggleButtonProps) => {
  const sidebarLayout = useSidebarLayout();

  if (!sidebarLayout) {
    return null;
  }

  const actionLabel = sidebarLayout.isSidebarVisible
    ? `Скрыть ${sidebarLabel}`
    : `Показать ${sidebarLabel}`;
  const buttonClassName = [styles.button, className].filter(Boolean).join(' ');

  return (
    <Tooltip content={actionLabel} position="bottom">
      <button
        type="button"
        data-button-height="auto"
        data-button-width="auto"
        data-sidebar-layout-toggle="true"
        className={buttonClassName}
        onClick={sidebarLayout.toggleSidebar}
        aria-label={actionLabel}
        aria-expanded={sidebarLayout.isSidebarVisible}
      >
        <PanelLeft size={18} strokeWidth={2} aria-hidden="true" />
      </button>
    </Tooltip>
  );
};

export default SidebarToggleButton;
