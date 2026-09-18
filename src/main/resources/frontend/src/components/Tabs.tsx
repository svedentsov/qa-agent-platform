import React, { FC, KeyboardEvent, ReactNode, useEffect, useId, useMemo, useRef } from 'react';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './Tabs.module.css';

export interface Tab {
  id: string;
  label: string;
  icon?: ReactNode;
  count?: number;
  /** Отключённая вкладка остаётся видимой, но пропускается клавиатурной навигацией. */
  disabled?: boolean;
  /** Содержимое панели, которую Tabs рендерит и связывает с вкладкой. */
  panel?: ReactNode;
  /** ID внешней панели, если её рендерит потребитель. */
  panelId?: string;
}

export interface TabsProps {
  tabs: Tab[];
  activeTab: string;
  onChange: (tabId: string) => void;
  ariaLabel?: string;
  /** Скрывает локальный переключатель, если навигация вынесена во внешнюю оболочку. */
  hideNavigation?: boolean;
  /**
   * @deprecated Используйте состояние activeTab. Свойство сохранено для
   * обратной совместимости и применяется через CSP-safe CSS-класс.
   */
  highlightStyle?: React.CSSProperties;
  className?: string;
  /** Базовый DOM id для aria-связей. По умолчанию генерируется автоматически. */
  id?: string;
  /** Разрешает локальному варианту вкладок задавать высоту кнопки самостоятельно. */
  tabButtonHeight?: 'platform' | 'auto';
}

const normalizeDomIdPart = (value: string): string => {
  const normalized = value.trim().replace(/[^a-zA-Z0-9_-]+/g, '-');
  return normalized || 'tab';
};

const pendingKeyboardFocusByTabsId = new Map<string, {
  tabId: string;
  requestedAt: number;
}>();

const KEYBOARD_FOCUS_REQUEST_TTL_MS = 5_000;

export const Tabs: FC<TabsProps> = ({
  tabs,
  activeTab,
  onChange,
  ariaLabel,
  hideNavigation = false,
  highlightStyle,
  className,
  id,
  tabButtonHeight = 'platform',
}) => {
  const generatedId = useId();
  const baseId = id ?? `tabs-${generatedId.replace(/:/g, '')}`;
  const buttonRefs = useRef(new Map<string, HTMLButtonElement>());

  const enabledTabs = useMemo(() => tabs.filter((tab) => !tab.disabled), [tabs]);
  const rovingTabId = enabledTabs.some((tab) => tab.id === activeTab)
    ? activeTab
    : enabledTabs[0]?.id;

  const idsByTab = useMemo(() => new Map(tabs.map((tab, index) => {
    const suffix = `${normalizeDomIdPart(tab.id)}-${index}`;
    const tabId = `${baseId}-tab-${suffix}`;
    const generatedPanelId = `${baseId}-panel-${suffix}`;
    const renderedPanelId = tab.panel !== undefined ? (tab.panelId ?? generatedPanelId) : undefined;
    return [tab.id, {
      tabId,
      panelId: tab.panelId ?? renderedPanelId,
      renderedPanelId,
    }] as const;
  })), [baseId, tabs]);

  useEffect(() => {
    const pendingFocus = pendingKeyboardFocusByTabsId.get(baseId);
    if (!pendingFocus || pendingFocus.tabId !== activeTab) return undefined;
    if (Date.now() - pendingFocus.requestedAt > KEYBOARD_FOCUS_REQUEST_TTL_MS) {
      pendingKeyboardFocusByTabsId.delete(baseId);
      return undefined;
    }

    window.requestAnimationFrame(() => {
      const target = buttonRefs.current.get(pendingFocus.tabId);
      if (target && !target.disabled) {
        target.focus({ preventScroll: true });
      }
      if (pendingKeyboardFocusByTabsId.get(baseId) === pendingFocus) {
        pendingKeyboardFocusByTabsId.delete(baseId);
      }
    });
    return undefined;
  }, [activeTab, baseId]);

  const activateAndFocus = (tab: Tab): void => {
    if (tab.disabled) return;
    pendingKeyboardFocusByTabsId.set(baseId, {
      tabId: tab.id,
      requestedAt: Date.now(),
    });
    buttonRefs.current.get(tab.id)?.focus();
    onChange(tab.id);
  };

  const handleTabKeyDown = (event: KeyboardEvent<HTMLButtonElement>, tabId: string): void => {
    if (enabledTabs.length === 0) return;

    const currentIndex = enabledTabs.findIndex((tab) => tab.id === tabId);
    if (currentIndex < 0) return;

    let nextTab: Tab | undefined;
    switch (event.key) {
      case 'ArrowRight':
        nextTab = enabledTabs[(currentIndex + 1) % enabledTabs.length];
        break;
      case 'ArrowLeft':
        nextTab = enabledTabs[(currentIndex - 1 + enabledTabs.length) % enabledTabs.length];
        break;
      case 'Home':
        nextTab = enabledTabs[0];
        break;
      case 'End':
        nextTab = enabledTabs[enabledTabs.length - 1];
        break;
      default:
        return;
    }

    event.preventDefault();
    activateAndFocus(nextTab);
  };

  const externalHighlightClassName = highlightStyle
    ? cspClassName(highlightStyle, styles.tabsHighlight)
    : '';
  const hasActiveTab = tabs.some((tab) => tab.id === activeTab && !tab.disabled);

  return (
    <>
      {!hideNavigation && <>
        <div
          className={`${styles.tabs} ${className || ''}`.trim()}
          role="tablist"
          aria-label={ariaLabel ?? 'Разделы'}
        >
          {externalHighlightClassName && (
            <div
              className={externalHighlightClassName}
              aria-hidden="true"
            />
          )}
          {tabs.map((tab) => {
            const tabIds = idsByTab.get(tab.id)!;
            const selected = activeTab === tab.id;

            return (
              <button
                key={tab.id}
                ref={(node) => {
                  if (node) buttonRefs.current.set(tab.id, node);
                  else buttonRefs.current.delete(tab.id);
                }}
                id={tabIds.tabId}
                type="button"
                data-button-height={tabButtonHeight === 'auto' ? 'auto' : undefined}
                data-highlight-id={tab.id}
                role="tab"
                aria-controls={tabIds.panelId}
                aria-selected={selected}
                tabIndex={tab.id === rovingTabId ? 0 : -1}
                disabled={tab.disabled}
                className={`${styles.tab} ${selected ? styles.tabActive : ''}`}
                onClick={() => onChange(tab.id)}
                onKeyDown={(event) => handleTabKeyDown(event, tab.id)}
              >
                {tab.icon && <span className={styles.tabIcon} aria-hidden="true">{tab.icon}</span>}
                <span className={styles.tabLabel}>{tab.label}</span>
                {tab.count !== undefined && (
                  <span
                    className={styles.tabCount}
                    data-tab-count={tab.count}
                    data-count-positive={tab.count > 0 ? 'true' : 'false'}
                  >
                    {tab.count}
                  </span>
                )}
              </button>
            );
          })}
        </div>

        <select
          className={styles.mobileSelect}
          aria-label={ariaLabel ?? 'Раздел'}
          value={hasActiveTab ? activeTab : ''}
          onChange={(event) => onChange(event.target.value)}
        >
          {!hasActiveTab && <option value="" disabled>Выберите раздел</option>}
          {tabs.map((tab) => (
            <option key={tab.id} value={tab.id} disabled={tab.disabled}>
              {tab.label}{tab.count !== undefined ? ` (${tab.count})` : ''}
            </option>
          ))}
        </select>
      </>}

      {tabs.map((tab) => {
        const tabIds = idsByTab.get(tab.id)!;
        if (tab.panel === undefined || !tabIds.renderedPanelId) return null;

        return (
          <div
            key={`${tab.id}-panel`}
            id={tabIds.renderedPanelId}
            role="tabpanel"
            aria-label={hideNavigation ? tab.label : undefined}
            aria-labelledby={hideNavigation ? undefined : tabIds.tabId}
            tabIndex={0}
            hidden={activeTab !== tab.id}
            className={styles.tabPanel}
          >
            {tab.panel}
          </div>
        );
      })}
    </>
  );
};
