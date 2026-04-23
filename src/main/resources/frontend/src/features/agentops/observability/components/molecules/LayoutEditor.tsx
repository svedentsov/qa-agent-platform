import React from 'react';
import { ArrowDown, ArrowUp, Eye, EyeOff } from 'lucide-react';
import { DashboardLayoutConfig, DashboardWidgetKey } from '../../types';
import styles from '../../styles/ObservabilityDashboard.module.css';

const WIDGET_LABELS: Record<DashboardWidgetKey, string> = {
  kpi: 'KPI cards',
  trends: 'Trends',
  groupsModels: 'Agent groups and models',
  runs: 'Runs table',
};

interface LayoutEditorProps {
  layout: DashboardLayoutConfig;
  onMove: (widgetKey: DashboardWidgetKey, direction: 'up' | 'down') => void;
  onToggleVisibility: (widgetKey: DashboardWidgetKey) => void;
  onToggleSidebar: () => void;
  onClose: () => void;
}

export const LayoutEditor: React.FC<LayoutEditorProps> = ({
  layout,
  onMove,
  onToggleVisibility,
  onToggleSidebar,
  onClose,
}) => {
  return (
    <div className={styles.layoutEditor}>
      <div className={styles.layoutEditorHeader}>
        <h3 className={styles.layoutEditorTitle}>Layout constructor</h3>
        <button className={styles.secondaryButton} onClick={onClose} type="button">
          Close
        </button>
      </div>
      <ul className={styles.layoutEditorList}>
        {layout.mainSectionOrder.map((widgetKey, index) => {
          const hidden = layout.hiddenSections.includes(widgetKey);
          return (
            <li key={widgetKey} className={styles.layoutEditorItem}>
              <span>{WIDGET_LABELS[widgetKey]}</span>
              <div className={styles.layoutEditorActions}>
                <button
                  className={styles.iconButton}
                  type="button"
                  onClick={() => onToggleVisibility(widgetKey)}
                  aria-label={hidden ? 'Show section' : 'Hide section'}
                >
                  {hidden ? <EyeOff size={14} /> : <Eye size={14} />}
                </button>
                <button
                  className={styles.iconButton}
                  type="button"
                  disabled={index === 0}
                  onClick={() => onMove(widgetKey, 'up')}
                  aria-label="Move up"
                >
                  <ArrowUp size={14} />
                </button>
                <button
                  className={styles.iconButton}
                  type="button"
                  disabled={index === layout.mainSectionOrder.length - 1}
                  onClick={() => onMove(widgetKey, 'down')}
                  aria-label="Move down"
                >
                  <ArrowDown size={14} />
                </button>
              </div>
            </li>
          );
        })}
      </ul>
      <label className={styles.sidebarToggle}>
        <input type="checkbox" checked={layout.showSidebar} onChange={onToggleSidebar} />
        Show right sidebar
      </label>
    </div>
  );
};
