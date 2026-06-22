import React, { FC, useState, useRef, memo } from 'react';
import {
    Sparkles,
    BadgeCheck,
    CreditCard,
    Bell,
    BookText,
    LogOut,
    LucideIcon
} from 'lucide-react';
import { Popover } from './Popover';
import { SystemMetricsWidget } from './SystemMetricsWidget';
import { useUserStore } from '../state/useUserStore';
import { useRouter } from '../hooks/useRouter';
import styles from './UserMenu.module.css';

interface MenuItemProps {
    icon: LucideIcon;
    label: string;
    onClick: () => void;
}

const MenuItem: FC<MenuItemProps> = ({ icon: Icon, label, onClick }) => (
    <button className={styles.menuItem} role="menuitem" onClick={onClick} type="button" data-button-height="auto">
        <Icon className={styles.menuItemIcon} />
        {label}
    </button>
);

export const UserMenu: FC = memo(() => {
    const [isOpen, setIsOpen] = useState(false);
    const triggerRef = useRef<HTMLButtonElement>(null);
    const { user, logout } = useUserStore();
    const { navigate } = useRouter();
    const displayUser = user ?? {
        name: 'Пользователь не указан',
        email: 'Профиль не настроен',
        initials: 'U',
        avatarUrl: undefined,
    };


    const handleLogout = () => {
        if (!user) {
            setIsOpen(false);
            return;
        }

        if (window.confirm('Вы уверены, что хотите выйти?')) {
            logout();
            setIsOpen(false);
        }
    };

    const trigger = (
        <div className={`${styles.userButtonShell} ${isOpen ? styles.active : ''}`}>
            <button
                ref={triggerRef}
                className={styles.userButton}
                data-button-height="auto"
                onClick={() => setIsOpen(!isOpen)}
                aria-label="Меню пользователя"
                aria-expanded={isOpen}
                aria-haspopup="menu"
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
            <SystemMetricsWidget inline />
        </div>
    );

    const menuContent = (
        <div className={styles.menuContainer} role="menu">
            <div role="group">
                <MenuItem icon={Sparkles} label="Перейти на Pro" onClick={() => setIsOpen(false)} />
            </div>
            <div className={styles.menuSeparator} />
            <div role="group">
                <MenuItem icon={BadgeCheck} label="Аккаунт" onClick={() => setIsOpen(false)} />
                <MenuItem icon={CreditCard} label="Оплата" onClick={() => setIsOpen(false)} />
                <MenuItem icon={Bell} label="Уведомления" onClick={() => setIsOpen(false)} />
                <MenuItem icon={BookText} label="Документация" onClick={() => { navigate('/docs'); setIsOpen(false); }} />
            </div>
            <div className={styles.menuSeparator} />
            {user && (
                <div role="group">
                    <MenuItem icon={LogOut} label="Выйти" onClick={handleLogout} />
                </div>
            )}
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
