import React, { FC, useCallback, useEffect, useRef, useState } from 'react';
import { PanelLeftClose, PanelLeftOpen } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { syncSidebarClass, useSidebarStore } from '../state/useSidebarStore';
import { PlatformMark } from './PlatformMark';
import styles from './SidebarHeader.module.css';

const isPrimaryMousePointer = (event: React.PointerEvent<HTMLElement>) => (
    (!event.pointerType || event.pointerType === 'mouse') && (event.button === 0 || event.button === undefined)
);

export const SidebarHeader: FC = () => {
    const { navigate } = useRouter();
    const { isCollapsed, toggle } = useSidebarStore();
    const [isHovered, setIsHovered] = useState(false);
    const suppressNextHeaderClickRef = useRef(false);
    const suppressNextLogoClickRef = useRef(false);

    useEffect(() => {
        syncSidebarClass(isCollapsed);
    }, [isCollapsed]);

    const clearSuppressedHeaderClick = useCallback(() => {
        window.setTimeout(() => {
            suppressNextHeaderClickRef.current = false;
        }, 0);
    }, []);

    const clearSuppressedLogoClick = useCallback(() => {
        window.setTimeout(() => {
            suppressNextLogoClickRef.current = false;
        }, 0);
    }, []);

    const handleLogoPress = useCallback(() => {
        toggle();
    }, [toggle]);

    const handleLogoPointerDown = (event: React.PointerEvent<HTMLButtonElement>) => {
        event.preventDefault();
        event.stopPropagation();

        if (!isPrimaryMousePointer(event)) {
            return;
        }

        suppressNextLogoClickRef.current = true;
        handleLogoPress();
    };

    const handleLogoClick = (event: React.MouseEvent<HTMLButtonElement>) => {
        event.preventDefault();
        event.stopPropagation();

        if (suppressNextLogoClickRef.current) {
            suppressNextLogoClickRef.current = false;
            return;
        }

        handleLogoPress();
    };

    const handleHeaderPress = useCallback(() => {
        navigate('/welcome');
    }, [navigate]);

    const handleHeaderPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
        if ((event.target as HTMLElement).closest(`.${styles.logoBox}`)) {
            return;
        }

        if (!isPrimaryMousePointer(event)) {
            return;
        }

        event.preventDefault();
        suppressNextHeaderClickRef.current = true;
        handleHeaderPress();
    };

    const handleHeaderClick = (event: React.MouseEvent<HTMLDivElement>) => {
        if ((event.target as HTMLElement).closest(`.${styles.logoBox}`)) {
            return;
        }

        if (suppressNextHeaderClickRef.current) {
            event.preventDefault();
            suppressNextHeaderClickRef.current = false;
            return;
        }

        event.preventDefault();
        handleHeaderPress();
    };

    return (
        <div className={styles.headerContainer}>
            <div
                className={styles.headerButton}
                onPointerDown={handleHeaderPointerDown}
                onPointerUp={clearSuppressedHeaderClick}
                onPointerCancel={clearSuppressedHeaderClick}
                onClick={handleHeaderClick}
                title="На главную"
            >
                <button
                    type="button"
                    className={styles.logoBox}
                    onMouseEnter={() => setIsHovered(true)}
                    onMouseLeave={() => setIsHovered(false)}
                    onPointerDown={handleLogoPointerDown}
                    onPointerUp={clearSuppressedLogoClick}
                    onPointerCancel={clearSuppressedLogoClick}
                    onClick={handleLogoClick}
                    aria-label={isCollapsed ? 'Развернуть панель' : 'Свернуть панель'}
                    title={isCollapsed ? 'Развернуть панель' : 'Свернуть панель'}
                    data-button-height="auto"
                >
                    {isHovered ? (
                        isCollapsed ? (
                            <PanelLeftOpen className={styles.logoIcon} />
                        ) : (
                            <PanelLeftClose className={styles.logoIcon} />
                        )
                    ) : (
                        <PlatformMark className={styles.logoIcon} />
                    )}
                </button>
                <div className={styles.infoBox}>
                    <span className={styles.projectName}>QA Agent Platform</span>
                    <span className={styles.projectPlan}>v1.1.2</span>
                </div>
            </div>
        </div>
    );
};
