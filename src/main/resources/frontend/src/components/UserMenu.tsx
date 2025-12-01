import React, { FC, useState, useRef, memo } from 'react';
import {
    ChevronsUpDown,
    Sparkles,
    BadgeCheck,
    CreditCard,
    Bell,
    LogOut,
    LucideIcon
} from 'lucide-react';
import { Popover } from './Popover';
import { useUserStore } from '../state/useUserStore';
import styles from './UserMenu.module.css';

interface MenuItemProps {
    icon: LucideIcon;
    label: string;
    onClick: () => void;
}

/**
 * Атомарный компонент пункта меню.
 */
const MenuItem: FC<MenuItemProps> = ({ icon: Icon, label, onClick }) => (
    <button className={styles.menuItem} role="menuitem" onClick={onClick}>
        <Icon className={styles.menuItemIcon} />
        {label}
    </button>
);

/**
 * Компонент меню пользователя с попапом.
 * Отображает текущего пользователя и предоставляет доступ к настройкам аккаунта.
 */
export const UserMenu: FC = memo(() => {
    const [isOpen, setIsOpen] = useState(false);
    const triggerRef = useRef<HTMLButtonElement>(null);
    const { user, logout } = useUserStore();

    if (!user) {
        return null; // Или рендер кнопки входа
    }

    const handleLogout = () => {
        if (window.confirm('Вы уверены, что хотите выйти?')) {
            logout();
            setIsOpen(false);
        }
    };

    const handleAction = (action: string) => {
        console.log(`User Action: ${action}`);
        setIsOpen(false);
    };

    const trigger = (
        <button
            ref={triggerRef}
            className={`${styles.userButton} ${isOpen ? styles.active : ''}`}
            onClick={() => setIsOpen(!isOpen)}
            aria-label="Меню пользователя"
            aria-expanded={isOpen}
            aria-haspopup="menu"
        >
            <div className={styles.userAvatar}>
                {user.avatarUrl ? (
                    <img src={user.avatarUrl} alt={user.name} style={{ borderRadius: 'inherit' }} />
                ) : (
                    user.initials
                )}
            </div>

            <div className={styles.userInfo}>
                <span className={styles.userName}>{user.name}</span>
                <span className={styles.userEmail}>{user.email}</span>
            </div>

            <ChevronsUpDown className={styles.menuIcon} />
        </button>
    );

    const menuContent = (
        <div className={styles.menuContainer} role="menu">
            <div className={styles.menuHeader}>
                 <div className={`${styles.userAvatar} ${styles.userAvatarSmall}`}>
                    {user.initials}
                </div>
                <div className={styles.userInfo}>
                    <span className={`${styles.userName} ${styles.userNameSmall}`}>{user.name}</span>
                    <span className={styles.userEmail}>{user.email}</span>
                </div>
            </div>

            <div role="group">
                <MenuItem icon={Sparkles} label="Перейти на Pro" onClick={() => handleAction('Upgrade')} />
            </div>

            <div className={styles.menuSeparator} />

            <div role="group">
                <MenuItem icon={BadgeCheck} label="Аккаунт" onClick={() => handleAction('Account')} />
                <MenuItem icon={CreditCard} label="Оплата" onClick={() => handleAction('Billing')} />
                <MenuItem icon={Bell} label="Уведомления" onClick={() => handleAction('Notifications')} />
            </div>

            <div className={styles.menuSeparator} />

            <div role="group">
                <MenuItem icon={LogOut} label="Выйти" onClick={handleLogout} />
            </div>
        </div>
    );

    return (
        <Popover
            trigger={trigger}
            isOpen={isOpen}
            onClose={() => setIsOpen(false)}
            triggerRef={triggerRef as any}
            position="right-end"
        >
            {menuContent}
        </Popover>
    );
});
