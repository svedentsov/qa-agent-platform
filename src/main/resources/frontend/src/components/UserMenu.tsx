import React, { FC, useCallback, useEffect, useLayoutEffect, useState, useRef, memo } from 'react';
import {
    BadgeCheck,
    Bell,
    BookText,
    Settings,
    LogOut,
    X,
    LucideIcon
} from 'lucide-react';
import { Menu, MenuItem as BaseMenuItem, MenuItemVariant } from './menu';
import { SystemMetricsWidget } from './SystemMetricsWidget';
import { useUserStore } from '../state/useUserStore';
import { useSidebarStore } from '../state/useSidebarStore';
import { useSettingsDialogStore } from '../state/useSettingsDialogStore';
import { useRouter } from '../hooks/useRouter';
import { clearAuthenticatedClientState } from '../features/auth/clearAuthenticatedState';
import { queryClient } from '../queryClient';
import styles from './UserMenu.module.css';

const MENU_HEIGHT_FALLBACK = 162;

const isPrimaryMousePointer = (event: React.PointerEvent<HTMLElement>) => (
    (!event.pointerType || event.pointerType === 'mouse') && (event.button === 0 || event.button === undefined)
);

interface MenuItemProps {
    icon?: LucideIcon;
    label: string;
    onClick: () => void;
    variant?: MenuItemVariant;
    disabled?: boolean;
}

const MenuItem: FC<MenuItemProps> = ({ icon: Icon, label, onClick, variant, disabled }) => (
    <BaseMenuItem
        className={styles.userMenuItem}
        icon={Icon ? <Icon size={16} strokeWidth={2} /> : undefined}
        label={label}
        onClick={onClick}
        variant={variant}
        disabled={disabled}
    />
);

export const UserMenu: FC = memo(() => {
    const [isOpen, setIsOpen] = useState(false);
    const [isConfirmingLogout, setIsConfirmingLogout] = useState(false);
    const [isLoggingOut, setIsLoggingOut] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const [isMetricsOpen, setIsMetricsOpen] = useState(false);
    const triggerRef = useRef<HTMLButtonElement>(null);
    const suppressNextClickRef = useRef(false);
    const isSidebarCollapsed = useSidebarStore((state) => state.isCollapsed);
    const openSettings = useSettingsDialogStore((state) => state.openSettings);
    const previousSidebarCollapsedRef = useRef(isSidebarCollapsed);
    const { user, logout } = useUserStore();
    const { navigate, replace } = useRouter();
    const displayUser = user ?? {
        name: 'Пользователь не указан',
        email: 'Профиль не настроен',
        initials: 'U',
        avatarUrl: undefined,
    };

    const updateMenuPosition = useCallback(() => {
        const trigger = triggerRef.current;

        if (!trigger) {
            return;
        }

        const rect = trigger.getBoundingClientRect();
        const sidebarRect = trigger.closest('aside')?.getBoundingClientRect();
        const menu = document.querySelector(`.${styles.userDropdownMenu}`);
        const measuredMenuHeight = menu instanceof HTMLElement
            ? menu.getBoundingClientRect().height
            : 0;
        const menuHeight = measuredMenuHeight > 0 ? measuredMenuHeight : MENU_HEIGHT_FALLBACK;
        setMenuPosition({
            top: rect.top - menuHeight,
            left: sidebarRect?.left ?? rect.left,
        });
    }, []);

    const toggleMenu = useCallback(() => {
        setIsOpen((current) => {
            const next = !current;

            if (next) {
                setIsMetricsOpen(false);
                updateMenuPosition();
            } else {
                setIsConfirmingLogout(false);
            }

            return next;
        });
    }, [updateMenuPosition]);

    const closeMenu = useCallback(() => {
        setIsOpen(false);
        setIsConfirmingLogout(false);

        if (document.activeElement === triggerRef.current) {
            triggerRef.current.blur();
        }
    }, []);

    const handleMetricsCollapsedChange = useCallback((isCollapsed: boolean) => {
        setIsMetricsOpen(!isCollapsed);
        if (!isCollapsed) {
            setIsOpen(false);
            setIsConfirmingLogout(false);
        }
    }, []);

    useLayoutEffect(() => {
        if (isOpen) {
            updateMenuPosition();
        }
    }, [isConfirmingLogout, isOpen, updateMenuPosition]);

    useEffect(() => {
        if (previousSidebarCollapsedRef.current === isSidebarCollapsed) {
            return;
        }

        previousSidebarCollapsedRef.current = isSidebarCollapsed;
        closeMenu();
    }, [closeMenu, isSidebarCollapsed]);

    const keepTriggerClickInside = useCallback((event: React.MouseEvent<HTMLDivElement> | React.TouchEvent<HTMLDivElement>) => {
        if (isOpen) {
            event.stopPropagation();
        }
    }, [isOpen]);

    const handleTriggerPointerDown = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
        if ((event.target as HTMLElement).closest('[data-sidebar-footer-action]')) {
            return;
        }

        if (!isPrimaryMousePointer(event)) {
            return;
        }

        suppressNextClickRef.current = true;
        toggleMenu();
    }, [toggleMenu]);

    const clearSuppressedClickAfterPointer = useCallback(() => {
        window.setTimeout(() => {
            suppressNextClickRef.current = false;
        }, 0);
    }, []);

    const handleTriggerClick = useCallback((event: React.MouseEvent<HTMLDivElement>) => {
        event.stopPropagation();

        if (suppressNextClickRef.current) {
            event.preventDefault();
            suppressNextClickRef.current = false;
            return;
        }

        toggleMenu();
    }, [toggleMenu]);

    const handleLogout = () => {
        if (!user) {
            setIsOpen(false);
            setIsConfirmingLogout(false);
            return;
        }

        // The menu uses a document-level `click` listener. Updating its children
        // synchronously disconnects the clicked node before that listener runs and
        // makes an inside click look like an outside one. Defer the confirmation
        // swap until native click propagation has completed.
        window.setTimeout(() => setIsConfirmingLogout(true), 0);
    };

    const cancelLogout = () => {
        // Keep the menu mounted until its document-level click handler has
        // classified this as an inside click, then restore the regular items.
        window.setTimeout(() => setIsConfirmingLogout(false), 0);
    };

    const confirmLogout = async () => {
        if (isLoggingOut) return;
        setIsLoggingOut(true);
        let reason = 'logged-out';
        try {
            await logout();
        } catch {
            reason = 'logout-failed';
        } finally {
            clearAuthenticatedClientState(queryClient);
            setIsLoggingOut(false);
            setIsConfirmingLogout(false);
            setIsOpen(false);
            replace(`/login?reason=${reason}`);
        }
    };

    const trigger = (
        <div
            className={`${styles.userMenuStack} ${isOpen ? styles.userMenuStackActive : ''}`}
            onMouseDown={keepTriggerClickInside}
            onTouchStart={keepTriggerClickInside}
            onPointerDown={handleTriggerPointerDown}
            onPointerUp={clearSuppressedClickAfterPointer}
            onPointerCancel={clearSuppressedClickAfterPointer}
            onClick={handleTriggerClick}
            data-sidebar-footer-trigger="true"
        >
            <div className={styles.userButtonShell}>
            <button
                ref={triggerRef}
                className={styles.userButton}
                data-button-height="auto"
                aria-label="Меню пользователя"
                aria-expanded={isOpen}
                aria-haspopup="menu"
                type="button"
            >
                <div className={styles.userAvatar}>
                    {displayUser.avatarUrl ? (
                        <img src={displayUser.avatarUrl} alt={displayUser.name} style={{ borderRadius: 'inherit' }} />
                    ) : (
                        displayUser.initials
                    )}
                </div>
                <div className={`${styles.userInfo} userInfo`}>
                    <div className={`${styles.userInfoContent} userInfoContent`}>
                        <span className={styles.userName}>{displayUser.name}</span>
                        <span className={styles.userEmail}>{displayUser.email}</span>
                    </div>
                </div>
            </button>
            <SystemMetricsWidget
                inline
                footerAction
                collapsed={!isMetricsOpen}
                onCollapsedChange={handleMetricsCollapsedChange}
            />
            </div>
        </div>
    );

    const menuContent = (
        <div className={styles.menuContainer}>
            <div role="group">
                <MenuItem icon={BadgeCheck} label="Аккаунт" onClick={() => setIsOpen(false)} />
                <MenuItem icon={Settings} label="Настройки" onClick={() => { openSettings(); setIsOpen(false); }} />
                <MenuItem icon={Bell} label="Уведомления" onClick={() => setIsOpen(false)} />
                <MenuItem icon={BookText} label="Документация" onClick={() => { navigate('/docs'); setIsOpen(false); }} />
                {user && !isConfirmingLogout && (
                    <MenuItem icon={LogOut} label="Выйти" onClick={handleLogout} />
                )}
            </div>
            {user && isConfirmingLogout && (
                <div className={styles.logoutConfirm} role="group" aria-label="Подтверждение выхода">
                    <p>Выйти из аккаунта?</p>
                    <div className={styles.logoutActions} role="group" aria-label="Действия подтверждения выхода">
                        <MenuItem
                            icon={LogOut}
                            label={isLoggingOut ? 'Завершаем сессию…' : 'Выйти'}
                            onClick={() => void confirmLogout()}
                            variant="danger"
                            disabled={isLoggingOut}
                        />
                        <MenuItem
                            icon={X}
                            label="Отмена"
                            onClick={cancelLogout}
                            disabled={isLoggingOut}
                        />
                    </div>
                </div>
            )}
        </div>
    );

    return (
        <>
            {trigger}
            <Menu
                isOpen={isOpen}
                position={menuPosition}
                onClose={closeMenu}
                minWidth={0}
                className={styles.userDropdownMenu}
                closeOnScroll={false}
                outsideCloseEvent="click"
            >
                {menuContent}
            </Menu>
        </>
    );
});
