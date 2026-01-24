import React, { FC, useState, useRef, memo } from 'react';
import {
    ChevronsUpDown,
    Sparkles,
    BadgeCheck,
    CreditCard,
    Bell,
    BookText,
    LogOut,
    LucideIcon
} from 'lucide-react';
import { Popover } from './Popover';
import { useUserStore } from '../state/useUserStore';
import { useRouter } from '../hooks/useRouter';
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

export const UserMenu: FC = memo(() => {
    const [isOpen, setIsOpen] = useState(false);
    const triggerRef = useRef<HTMLButtonElement>(null);
    const { user, logout } = useUserStore();
    const { navigate } = useRouter();

    if (!user) return null;

    const handleLogout = () => {
        if (window.confirm('Вы уверены, что хотите выйти?')) {
            logout();
            setIsOpen(false);
        }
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
                <MenuItem icon={Sparkles} label="Перейти на Pro" onClick={() => setIsOpen(false)} />
            </div>

            <div className={styles.menuSeparator} />

            <div role="group">
                <MenuItem icon={BadgeCheck} label="Аккаунт" onClick={() => setIsOpen(false)} />
                <MenuItem icon={CreditCard} label="Оплата" onClick={() => setIsOpen(false)} />
                <MenuItem icon={Bell} label="Уведомления" onClick={() => setIsOpen(false)} />
                <MenuItem
                    icon={BookText}
                    label="Документация"
                    onClick={() => {
                        navigate('/docs');
                        setIsOpen(false);
                    }}
                />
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
