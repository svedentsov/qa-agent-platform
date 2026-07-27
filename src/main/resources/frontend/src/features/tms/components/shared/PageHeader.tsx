import React from 'react';
import { ArrowLeft, ChevronUp, ChevronDown } from 'lucide-react';
import { Button } from '../../../../components/elements';
import { ToggleGroup, ToggleOption } from '../../../../components/toggle-group';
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
  iconOnly?: boolean;
  mobileIconOnly?: boolean;
}

export interface NavigationControls {
  currentIndex: number;
  totalCount: number;
  onPrev?: () => void;
  onNext?: () => void;
  hasPrev?: boolean;
  hasNext?: boolean;
}

export interface HeaderTab {
  id: string;
  label: string;
}

export interface PageHeaderProps {
  title: string;
  leading?: React.ReactNode;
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
  navigation?: NavigationControls;
}

export const PageHeader: React.FC<PageHeaderProps> = ({
  title,
  leading,
  subtitle,
  onBack,
  badges,
  actions,
  children,
  tabs,
  activeTab,
  onTabChange,
  navigation,
}) => {
  // Конвертируем HeaderTab[] в ToggleOption[]
  const toggleOptions: ToggleOption[] | undefined = tabs?.map(tab => ({
    id: tab.id,
    label: tab.label,
  }));

  return (
    <div
      data-app-page-header="true"
      data-page-header-layout="compact"
      className={sharedStyles['page-header']}
    >
      {leading}
      {onBack && (
        <Button
          variant="ghost"
          onClick={onBack}
          aria-label="Nazad"
          icon={<ArrowLeft size={20} />}
        />
      )}
      <div
        data-app-page-header-leading="true"
        className={sharedStyles['header-content']}
      >
        <h1 data-app-page-header-title="true">{title}</h1>
        {badges}
        {subtitle && (
          <span
            data-app-page-header-meta="true"
            className={sharedStyles['header-subtitle']}
          >
            {subtitle}
          </span>
        )}
      </div>
      {toggleOptions && toggleOptions.length > 0 && (
        <ToggleGroup
          options={toggleOptions}
          activeOption={activeTab || ''}
          onChange={(id) => onTabChange?.(id)}
          className={sharedStyles['header-tab-list']}
          persistState={false}
        />
      )}
      {actions && actions.length > 0 && (
        <div
          data-app-page-header-actions="true"
          className={sharedStyles['header-actions']}
        >
          {/* Навигация между тест-кейсами */}
          {navigation && navigation.totalCount > 0 && (
            <div className={sharedStyles['navigation-controls']}>
              <span className={sharedStyles['navigation-counter']}>
                {navigation.currentIndex + 1}/{navigation.totalCount}
              </span>
              <div className={sharedStyles['navigation-buttons']}>
                <Button
                  variant="ghost"
                  iconOnly
                  icon={<ChevronUp size={16} />}
                  onClick={navigation.onPrev}
                  disabled={!navigation.hasPrev}
                  title={navigation.hasPrev ? 'Предыдущий тест-кейс' : 'Нет предыдущего тест-кейса'}
                />
                <Button
                  variant="ghost"
                  iconOnly
                  icon={<ChevronDown size={16} />}
                  onClick={navigation.onNext}
                  disabled={!navigation.hasNext}
                  title={navigation.hasNext ? 'Следующий тест-кейс' : 'Нет следующего тест-кейса'}
                />
              </div>
            </div>
          )}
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
              iconOnly={action.iconOnly}
              data-page-header-mobile-icon-only={action.mobileIconOnly ? 'true' : undefined}
              aria-label={action.mobileIconOnly ? action.label : undefined}
            >
              <span data-page-header-action-label="true">{action.label}</span>
            </Button>
          ))}
        </div>
      )}
      {children}
    </div>
  );
};
