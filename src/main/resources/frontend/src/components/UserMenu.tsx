import React, { FC, useCallback, useEffect, useId, useLayoutEffect, useState, useRef, memo } from 'react';
import {
    BadgeCheck,
    Bell,
    BookText,
    Settings,
    LogOut,
    X,
    LucideIcon
} from 'lucide-react';
import {
    Menu,
    MenuDivider,
    MenuItem as BaseMenuItem,
    MenuItemVariant,
    type MenuCloseReason,
} from './menu';
import { useUserStore } from '../state/useUserStore';
import { useSettingsDialogStore } from '../state/useSettingsDialogStore';
import { useRouter } from '../hooks/useRouter';
import { clearAuthenticatedClientState } from '../features/auth/clearAuthenticatedState';
import { queryClient } from '../queryClient';
import styles from './UserMenu.module.css';

const MENU_WIDTH_FALLBACK = 224;
const MENU_TRIGGER_GAP = 8;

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
    const triggerRef = useRef<HTMLButtonElement>(null);
    const menuId = useId();
    const triggerId = `${menuId}-trigger`;
    const openSettings = useSettingsDialogStore((state) => state.openSettings);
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
        const menu = document.querySelector(`.${styles.userDropdownMenu}`);
        const measuredMenuWidth = menu instanceof HTMLElement
            ? menu.getBoundingClientRect().width
            : 0;
        const menuWidth = measuredMenuWidth > 0 ? measuredMenuWidth : MENU_WIDTH_FALLBACK;
        setMenuPosition({
            top: rect.bottom + MENU_TRIGGER_GAP,
            left: rect.right - menuWidth,
        });
    }, []);

    const toggleMenu = useCallback(() => {
        setIsOpen((current) => {
            const next = !current;

            if (next) {
                updateMenuPosition();
            } else {
                setIsConfirmingLogout(false);
            }

            return next;
        });
    }, [updateMenuPosition]);

    const closeMenu = useCallback((reason?: MenuCloseReason) => {
        setIsOpen(false);
        setIsConfirmingLogout(false);

        if (reason === 'escape') {
            triggerRef.current?.focus({ preventScroll: true });
        }
    }, []);

    useLayoutEffect(() => {
        if (isOpen) {
            updateMenuPosition();
        }
    }, [isConfirmingLogout, isOpen, updateMenuPosition]);

    useEffect(() => {
        if (!isOpen) return;

        window.addEventListener('resize', updateMenuPosition);
        return () => window.removeEventListener('resize', updateMenuPosition);
    }, [isOpen, updateMenuPosition]);

    const handleLogout = () => {
        if (!user) {
            setIsOpen(false);
            setIsConfirmingLogout(false);
            return;
        }

        // Keep the menu tree stable until the native click sequence completes.
        window.setTimeout(() => setIsConfirmingLogout(true), 0);
    };

    const cancelLogout = () => {
        // Restore the regular actions after the current menu interaction settles.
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
            className={styles.userMenuHost}
            data-app-user-menu-host="true"
        >
            <button
                ref={triggerRef}
                id={triggerId}
                className={`${styles.userButton} ${isOpen ? styles.userButtonOpen : ''}`}
                data-button-height="auto"
                aria-label="Меню пользователя"
                aria-expanded={isOpen}
                aria-haspopup="menu"
                aria-controls={menuId}
                type="button"
                title={displayUser.name}
                onClick={toggleMenu}
            >
                <div className={styles.userAvatar}>
                    {displayUser.avatarUrl ? (
                        <img src={displayUser.avatarUrl} alt="" />
                    ) : (
                        displayUser.initials
                    )}
                </div>
            </button>
        </div>
    );

    const menuContent = (
        <div className={styles.menuContainer}>
            <div className={styles.userIdentity} role="group" aria-label="Текущий пользователь">
                <div className={`${styles.userAvatar} ${styles.userIdentityAvatar}`} aria-hidden="true">
                    {displayUser.avatarUrl ? (
                        <img src={displayUser.avatarUrl} alt="" />
                    ) : (
                        displayUser.initials
                    )}
                </div>
                <div className={styles.userInfo}>
                    <span className={styles.userName}>{displayUser.name}</span>
                    <span className={styles.userEmail}>{displayUser.email}</span>
                </div>
            </div>
            <MenuDivider className={styles.userIdentityDivider} />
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
                outsideCloseEvent="mousedown"
                outsideBoundaryRef={triggerRef}
                id={menuId}
                ariaLabelledBy={triggerId}
            >
                {menuContent}
            </Menu>
        </>
    );
});
