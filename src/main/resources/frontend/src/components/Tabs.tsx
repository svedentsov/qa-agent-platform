import React, { FC, ReactNode, useRef, useEffect, useState } from 'react';
import { useSlidingHighlight } from '../hooks/useSlidingHighlight';
import styles from './Tabs.module.css';

export interface Tab {
  id: string;
  label: string;
  icon?: ReactNode;
  count?: number;
}

export interface TabsProps {
  tabs: Tab[];
  activeTab: string;
  onChange: (tabId: string) => void;
  ariaLabel?: string;
  highlightStyle?: React.CSSProperties;
  className?: string;
}

export const Tabs: FC<TabsProps> = ({
  tabs,
  activeTab,
  onChange,
  ariaLabel,
  highlightStyle: externalHighlightStyle,
  className
}) => {
  const tabsRef = useRef<HTMLDivElement>(null);
  const [highlightKey, setHighlightKey] = useState(0);
  
  // Используем хук для подсветки - internal подсветка
  const internalHighlightStyle = useSlidingHighlight(
    tabsRef, 
    activeTab, 
    { direction: 'horizontal' },
    [activeTab, highlightKey]
  );
  
  // Используем внешний стиль если передан, иначе внутренний
  const finalHighlightStyle = externalHighlightStyle || internalHighlightStyle;

  // Обновляем подсветку при изменении activeTab
  useEffect(() => {
    setHighlightKey(prev => prev + 1);
  }, [activeTab]);

  return (
    <div 
      ref={tabsRef}
      className={`${styles.tabs} ${className || ''}`} 
      role="tablist"
      aria-label={ariaLabel}
    >
      <div 
        className={styles.tabsHighlight} 
        style={finalHighlightStyle} 
        aria-hidden="true" 
      />
      {tabs.map((tab) => (
        <button
          key={tab.id}
          data-highlight-id={tab.id}
          role="tab"
          aria-selected={activeTab === tab.id}
          className={`${styles.tab} ${activeTab === tab.id ? styles.tabActive : ''}`}
          onClick={() => onChange(tab.id)}
        >
          {tab.icon && <span className={styles.tabIcon}>{tab.icon}</span>}
          <span className={styles.tabLabel}>{tab.label}</span>
          {tab.count !== undefined && (
            <span className={styles.tabCount}>{tab.count}</span>
          )}
        </button>
      ))}
    </div>
  );
};
