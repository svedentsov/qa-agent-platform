import React, { useRef } from 'react';
import { ArrowLeft } from 'lucide-react';
import { Button } from '../../../../components/elements';
import sharedStyles from '../../pages/styles/shared.module.css';

export interface PageHeaderAction {
  label: string;
  onClick?: () => void;
  variant?: 'primary' | 'secondary' | 'danger' | 'success';
  icon?: React.ReactNode;
  loading?: boolean;
  disabled?: boolean;
  title?: string;
  className?: string;
}

export interface HeaderTab {
  id: string;
  label: string;
}

export interface PageHeaderProps {
  title: string;
  subtitle?: string;
  onBack?: () => void;
  backPath?: string;
  badges?: React.ReactNode;
  actions?: PageHeaderAction[];
  children?: React.ReactNode;
  tabs?: HeaderTab[];
  activeTab?: string;
  onTabChange?: (tabId: string) => void;
  tabsHighlightStyle?: React.CSSProperties;
  tabsRef?: React.RefObject<HTMLDivElement>;
}

export const PageHeader: React.FC<PageHeaderProps> = ({
  title,
  subtitle,
  onBack,
  badges,
  actions,
  children,
  tabs,
  activeTab,
  onTabChange,
  tabsHighlightStyle,
  tabsRef,
}) => {
  const defaultTabsRef = useRef<HTMLDivElement>(null);
  const tabsContainerRef = tabsRef || defaultTabsRef;

  return (
    <div className={sharedStyles['page-header']}>
      {onBack && (
        <Button
          variant="ghost"
          onClick={onBack}
          aria-label="Nazad"
          icon={<ArrowLeft size={20} />}
        />
      )}
      <div className={sharedStyles['header-content']}>
        <h1>{title}</h1>
        {badges}
        {subtitle && <span className={sharedStyles['header-subtitle']}>{subtitle}</span>}
      </div>
      {tabs && tabs.length > 0 && (
        <div className={sharedStyles['header-tabs']} ref={tabsContainerRef}>
          {tabsHighlightStyle && (
            <div
              className={sharedStyles['header-tabsHighlight']}
              style={tabsHighlightStyle}
            />
          )}
          {tabs.map((tab) => (
            <button
              key={tab.id}
              data-highlight-id={tab.id}
              className={`${sharedStyles['header-tab']} ${
                activeTab === tab.id ? sharedStyles['header-tabActive'] : ''
              }`}
              onClick={() => onTabChange?.(tab.id)}
              type="button"
            >
              {tab.label}
            </button>
          ))}
        </div>
      )}
      {actions && actions.length > 0 && (
        <div className={sharedStyles['header-actions']}>
          {actions.map((action, index) => (
            <Button
              key={index}
              variant={action.variant || 'secondary'}
              onClick={action.onClick}
              icon={action.icon}
              loading={action.loading}
              disabled={action.disabled}
              title={action.title}
              className={action.className}
            >
              {action.label}
            </Button>
          ))}
        </div>
      )}
      {children}
    </div>
  );
};
