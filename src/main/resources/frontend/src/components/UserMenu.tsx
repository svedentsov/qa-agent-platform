import React, { FC, useState, useRef } from 'react';
import {
    ChevronsUpDown,
    Sparkles,
    BadgeCheck,
    CreditCard,
    Bell,
    LogOut
} from 'lucide-react';
import { Popover } from './Popover';
import styles from './RootSidebar.module.css';

// Интерфейс больше не нужен, так как пропсов нет
// interface UserMenuProps {}

const CURRENT_USER = {
    name: 'Admin User',
    email: 'admin@ragollama.com',
    initials: 'AD'
};

export const UserMenu: FC = () => {
    const [isOpen, setIsOpen] = useState(false);
    const triggerRef = useRef<HTMLButtonElement>(null);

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
                {CURRENT_USER.initials}
            </div>

            <div className={styles.userInfo}>
                <span className={styles.userName}>{CURRENT_USER.name}</span>
                <span className={styles.userEmail}>{CURRENT_USER.email}</span>
            </div>

            <ChevronsUpDown size={16} className={styles.menuIcon} />
        </button>
    );

    const menuContent = (
        <div className={styles.menuContainer} role="menu">
            <div className={styles.menuHeader}>
                 <div className={styles.userAvatar}>
                    {CURRENT_USER.initials}
                </div>
                <div className={styles.userInfo}>
                    <span className={styles.userName}>{CURRENT_USER.name}</span>
                    <span className={styles.userEmail}>{CURRENT_USER.email}</span>
                </div>
            </div>

            <div role="group">
                <button className={styles.menuItem} role="menuitem" onClick={() => console.log('Upgrade')}>
                    <Sparkles className={styles.menuItemIcon} />
                    Перейти на Pro
                </button>
            </div>

            <div className={styles.menuSeparator} />

            <div role="group">
                <button className={styles.menuItem} role="menuitem" onClick={() => console.log('Account')}>
                    <BadgeCheck className={styles.menuItemIcon} />
                    Аккаунт
                </button>
                <button className={styles.menuItem} role="menuitem" onClick={() => console.log('Billing')}>
                    <CreditCard className={styles.menuItemIcon} />
                    Оплата
                </button>
                <button className={styles.menuItem} role="menuitem" onClick={() => console.log('Notifications')}>
                    <Bell className={styles.menuItemIcon} />
                    Уведомления
                </button>
            </div>

            <div className={styles.menuSeparator} />

            <div role="group">
                <button className={styles.menuItem} role="menuitem" onClick={() => console.log('Log out')}>
                    <LogOut className={styles.menuItemIcon} />
                    Выйти
                </button>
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
};
