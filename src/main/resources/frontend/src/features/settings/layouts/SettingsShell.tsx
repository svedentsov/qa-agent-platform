import { createPortal } from 'react-dom';
import { useEffect, useId, useRef } from 'react';
import type {
    FC,
    KeyboardEvent as ReactKeyboardEvent,
    MouseEvent as ReactMouseEvent,
    ReactNode,
} from 'react';
import { X } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { SectionHeader } from '../../../components';
import styles from './SettingsShell.module.css';

export interface NavItemDef {
    id: string;
    label: string;
    icon: LucideIcon;
    category?: string;
    description?: string;
}

type SettingsPresentation = 'page' | 'dialog';

interface SettingsShellProps {
    navItems: NavItemDef[];
    activeTabId: string;
    onTabChange: (id: string) => void;
    pageTitle: string;
    pageDescription?: string;
    hideSidebar?: boolean;
    flushPageContent?: boolean;
    pageContentAs?: 'main' | 'div';
    presentation?: SettingsPresentation;
    dialogTitle?: string;
    onClose?: () => void;
    children: ReactNode;
}

const safeDomId = (value: string): string => value.replace(/[^a-zA-Z0-9_-]/g, '-');

export const SettingsShell: FC<SettingsShellProps> = ({
    navItems,
    activeTabId,
    onTabChange,
    pageTitle,
    pageDescription,
    hideSidebar = false,
    flushPageContent = false,
    pageContentAs = 'main',
    presentation = 'page',
    dialogTitle = 'Настройки',
    onClose,
    children,
}) => {
    const dialogRef = useRef<HTMLElement>(null);
    const closeButtonRef = useRef<HTMLButtonElement>(null);
    const tabRefs = useRef<Record<string, HTMLButtonElement | null>>({});
    const titleId = `settings-dialog-${useId().replace(/:/g, '')}`;
    const activeTabDomId = `settings-tab-${safeDomId(activeTabId)}`;
    const activePanelDomId = `settings-panel-${safeDomId(activeTabId)}`;

    useEffect(() => {
        if (presentation !== 'dialog') return undefined;

        const previouslyFocused = document.activeElement instanceof HTMLElement
            ? document.activeElement
            : null;
        const rootLayout = document.getElementById('root-layout');
        const bodyOverflow = document.body.style.overflow;
        const hadInert = rootLayout?.hasAttribute('inert') ?? false;
        const previousAriaHidden = rootLayout?.getAttribute('aria-hidden') ?? null;

        document.body.style.overflow = 'hidden';
        rootLayout?.setAttribute('inert', '');
        rootLayout?.setAttribute('aria-hidden', 'true');
        dialogRef.current?.focus({ preventScroll: true });

        return () => {
            document.body.style.overflow = bodyOverflow;
            if (rootLayout) {
                if (!hadInert) rootLayout.removeAttribute('inert');
                if (previousAriaHidden === null) rootLayout.removeAttribute('aria-hidden');
                else rootLayout.setAttribute('aria-hidden', previousAriaHidden);
            }
            if (previouslyFocused?.isConnected) previouslyFocused.focus({ preventScroll: true });
        };
    }, [presentation]);

    const handleDialogKeyDown = (event: ReactKeyboardEvent<HTMLElement>) => {
        if (event.key === 'Escape') {
            event.preventDefault();
            event.stopPropagation();
            onClose?.();
            return;
        }

        const target = event.target as HTMLElement;
        if (target.getAttribute('role') === 'tab') {
            const activeIndex = navItems.findIndex((item) => item.id === activeTabId);
            let nextIndex = activeIndex;

            if (event.key === 'ArrowDown' || event.key === 'ArrowRight') {
                nextIndex = (Math.max(activeIndex, 0) + 1) % navItems.length;
            } else if (event.key === 'ArrowUp' || event.key === 'ArrowLeft') {
                nextIndex = (Math.max(activeIndex, 0) - 1 + navItems.length) % navItems.length;
            } else if (event.key === 'Home') {
                nextIndex = 0;
            } else if (event.key === 'End') {
                nextIndex = navItems.length - 1;
            } else {
                nextIndex = -1;
            }

            if (nextIndex >= 0 && navItems[nextIndex]) {
                event.preventDefault();
                const nextItem = navItems[nextIndex];
                tabRefs.current[nextItem.id]?.focus();
                onTabChange(nextItem.id);
            }
            return;
        }

        if (event.key !== 'Tab' || !dialogRef.current) return;

        const focusable = Array.from(dialogRef.current.querySelectorAll<HTMLElement>(
            'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
        )).filter((element) => {
            const elementStyles = window.getComputedStyle(element);
            return elementStyles.display !== 'none' && elementStyles.visibility !== 'hidden';
        });

        if (focusable.length === 0) return;
        const first = focusable[0];
        const last = focusable[focusable.length - 1];
        if (event.shiftKey && (document.activeElement === first || document.activeElement === dialogRef.current)) {
            event.preventDefault();
            last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
            event.preventDefault();
            first.focus();
        }
    };

    if (presentation === 'page') {
        const PageContent = pageContentAs;
        return (
            <div className={styles.pageContainer}>
                {!hideSidebar && (
                    <aside className={`${styles.pageSidebar} customScrollbar`} aria-label="Разделы настроек">
                        {navItems.map((item) => {
                            const Icon = item.icon;
                            return (
                                <button
                                    key={item.id}
                                    type="button"
                                    className={`${styles.pageNavItem} ${activeTabId === item.id ? styles.pageNavItemActive : ''}`}
                                    onClick={() => onTabChange(item.id)}
                                >
                                    <Icon size={18} aria-hidden="true" />
                                    {item.label}
                                </button>
                            );
                        })}
                    </aside>
                )}

                <PageContent className={`${styles.pageContentArea} customScrollbar`}>
                    <div className={`${styles.pageContentWrapper} ${flushPageContent ? styles.pageContentWrapperFlush : ''}`.trim()}>
                        {(pageTitle || pageDescription) && (
                            <SectionHeader
                                isPageHeader
                                title={pageTitle}
                                subtitle={pageDescription}
                            />
                        )}
                        {children}
                    </div>
                </PageContent>
            </div>
        );
    }

    const dialog = (
        <div
            className={styles.backdrop}
            data-testid="settings-backdrop"
            onMouseDown={(event: ReactMouseEvent<HTMLDivElement>) => {
                if (event.target === event.currentTarget) onClose?.();
            }}
        >
            <section
                ref={dialogRef}
                className={styles.dialog}
                role="dialog"
                aria-modal="true"
                aria-labelledby={titleId}
                tabIndex={-1}
                onKeyDown={handleDialogKeyDown}
            >
                <h1 id={titleId} className={styles.srOnly}>{dialogTitle}</h1>

                <aside className={styles.dialogSidebar}>
                    <div className={styles.dialogSidebarHeader}>
                        <button
                            ref={closeButtonRef}
                            type="button"
                            className={styles.closeButton}
                            aria-label="Закрыть"
                            data-button-height="auto"
                            data-button-width="auto"
                            onClick={onClose}
                        >
                            <X size={20} strokeWidth={1.8} aria-hidden="true" />
                        </button>
                    </div>

                    <div
                        className={`${styles.dialogTabList} customScrollbar`}
                        role="tablist"
                        aria-label="Разделы настроек"
                        aria-orientation="vertical"
                    >
                        {navItems.map((item) => {
                            const Icon = item.icon;
                            const selected = activeTabId === item.id;
                            const tabId = `settings-tab-${safeDomId(item.id)}`;
                            const panelId = `settings-panel-${safeDomId(item.id)}`;
                            return (
                                <button
                                    key={item.id}
                                    ref={(element) => { tabRefs.current[item.id] = element; }}
                                    id={tabId}
                                    type="button"
                                    role="tab"
                                    aria-selected={selected}
                                    aria-controls={panelId}
                                    tabIndex={selected ? 0 : -1}
                                    title={item.description}
                                    className={`${styles.dialogTab} ${selected ? styles.dialogTabActive : ''}`}
                                    data-button-height="auto"
                                    onClick={() => onTabChange(item.id)}
                                >
                                    <Icon size={18} strokeWidth={1.8} aria-hidden="true" />
                                    <span>{item.label}</span>
                                </button>
                            );
                        })}
                    </div>
                </aside>

                <div className={styles.dialogContentColumn}>
                    <header className={styles.dialogContentHeader}>
                        <h2>{pageTitle || dialogTitle}</h2>
                        {pageDescription && <p>{pageDescription}</p>}
                    </header>
                    <div
                        id={activePanelDomId}
                        className={`${styles.dialogContentScroll} customScrollbar`}
                        role="tabpanel"
                        aria-labelledby={activeTabDomId}
                        tabIndex={0}
                    >
                        <div className={styles.dialogContentWrapper} data-settings-modal-content>
                            {children}
                        </div>
                    </div>
                </div>
            </section>
        </div>
    );

    return createPortal(dialog, document.body);
};
