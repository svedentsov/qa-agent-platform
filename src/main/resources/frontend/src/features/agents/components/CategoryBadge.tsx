import React, { FC } from 'react';
import type { AgentCategory, CategoryInfo } from '../types';
import * as LucideIcons from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from './CategoryBadge.module.css';

// Mapping icon names to Lucide components
const iconMap: Record<string, LucideIcon> = {
    'shield': LucideIcons.Shield,
    'flask': LucideIcons.FlaskConical,
    'code': LucideIcons.Code,
    'chart': LucideIcons.BarChart3,
    'git-branch': LucideIcons.GitBranch,
    'scale': LucideIcons.Scale,
    'database': LucideIcons.Database,
    'book-open': LucideIcons.BookOpen,
    'zap': LucideIcons.Zap,
    'layout': LucideIcons.Layout,
    'server': LucideIcons.Server,
    'link': LucideIcons.Link,
    'alert-triangle': LucideIcons.AlertTriangle,
    'target': LucideIcons.Target,
};

interface CategoryBadgeProps {
    category: AgentCategory | undefined;
    categoryInfo?: CategoryInfo;
    size?: 'sm' | 'md' | 'lg';
    showIcon?: boolean;
    showNativeTitle?: boolean;
    onClick?: () => void;
}

export const CategoryBadge: FC<CategoryBadgeProps> = ({ 
    category, 
    categoryInfo,
    size = 'md',
    showIcon = true,
    showNativeTitle = true,
    onClick 
}) => {
    if (!category) {
        return (
            <span className={`${styles.badge} ${styles[size]} ${styles.default}`}>
                Без категории
            </span>
        );
    }

    const requestedColor = categoryInfo?.color?.trim() ?? '';
    const color = /^#[0-9a-f]{6}$/i.test(requestedColor)
        ? requestedColor
        : 'hsl(var(--muted-foreground))';
    const icon = categoryInfo?.icon || 'chart';
    const displayName = categoryInfo?.displayName || category;
    const IconComponent = iconMap[icon] || LucideIcons.Tag;

    const badgeStyle = {
        '--category-color': color,
        '--category-bg': `color-mix(in srgb, ${color} 12%, transparent)`,
    } as React.CSSProperties;

    return (
        <span 
            className={cspClassName(
                badgeStyle,
                `${styles.badge} ${styles[size]} ${onClick ? styles.clickable : ''}`,
            )}
            onClick={onClick}
            title={showNativeTitle ? (categoryInfo?.description || displayName) : undefined}
        >
            {showIcon && <IconComponent size={size === 'sm' ? 12 : size === 'lg' ? 18 : 14} className={styles.icon} />}
            <span className={styles.label}>{displayName}</span>
        </span>
    );
};
