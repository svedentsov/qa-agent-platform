import React, { FC, useRef, useEffect, useState } from 'react';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { ToggleButton, ToggleHighlight } from '../atoms';
import styles from '../styles/ToggleGroup.module.css';

export interface ToggleOption {
    /** Уникальный идентификатор опции */
    id: string;
    /** DOM id for accessibility relationships. */
    elementId?: string;
    /** ID of the region controlled by this option. */
    ariaControls?: string;
    /** Текст опции */
    label: string;
    /** Иконка (опционально) */
    icon?: React.ReactNode;
    /** Показывать только иконку (без текста) */
    iconOnly?: boolean;
}

export interface ToggleGroupProps {
    /** Массив опций для переключения */
    options: ToggleOption[];
    /** ID активной опции */
    activeOption: string;
    /** Обработчик изменения активной опции */
    onChange: (optionId: string) => void;
    /** Дополнительный className для контейнера */
    className?: string;
    /** Размер кнопок */
    size?: 'sm' | 'md' | 'lg';
    /** Вариант отображения */
    variant?: 'default' | 'pills' | 'underline';
    /** Отключить hover эффект (белый фон) */
    noHover?: boolean;
    /** Сохранять выбранную опцию в localStorage */
    persistState?: boolean;
    /** Ключ для localStorage (если не задан, генерируется автоматически) */
    persistenceKey?: string;
    /** Для двух опций: клик по активной кнопке переключает на вторую */
    toggleOnActiveClick?: boolean;
    /** Доступное имя группы переключателей */
    ariaLabel?: string;
    /** Semantic role of the group; radiogroup remains the default. */
    semanticRole?: 'radiogroup' | 'tablist';
}

/**
 * Молекула: Группа переключателей
 * 
 * Комбинирует атомы ToggleButton и ToggleHighlight для создания
 * функциональной группы переключателей с анимированной подсветкой.
 * 
 * @example
 * const options = [
 *   { id: 'cases', label: 'Тест-кейсы' },
 *   { id: 'runs', label: 'Прогоны' },
 *   { id: 'plans', label: 'Планы' },
 * ];
 * 
 * <ToggleGroup
 *   options={options}
 *   activeOption={activeTab}
 *   onChange={setActiveTab}
 * />
 */
export const ToggleGroup: FC<ToggleGroupProps> = ({
    options,
    activeOption,
    onChange,
    className,
    size = 'md',
    variant = 'default',
    noHover = false,
    persistState = true,
    persistenceKey,
    toggleOnActiveClick = false,
    ariaLabel,
    semanticRole = 'radiogroup',
}) => {
    const containerRef = useRef<HTMLDivElement>(null);
    const [highlightKey, setHighlightKey] = useState(0);
    const hasRestoredRef = useRef(false);

    const storageKey = React.useMemo(() => {
        if (!persistState) return null;
        const optionIds = options.map((option) => option.id).join('|');
        const path = typeof window !== 'undefined' ? window.location.pathname : 'global';
        return persistenceKey || `toggle-group:${path}:${optionIds}`;
    }, [persistState, persistenceKey, options]);

    useEffect(() => {
        hasRestoredRef.current = false;
    }, [storageKey]);

    // Используем хук для подсветки
    const highlightStyle = useSlidingHighlight(
        containerRef,
        activeOption,
        { direction: 'horizontal' },
        [activeOption, highlightKey]
    );

    // Обновляем подсветку при изменении activeOption
    useEffect(() => {
        setHighlightKey(prev => prev + 1);
    }, [activeOption]);

    // Восстанавливаем состояние из localStorage один раз при маунте/смене ключа
    useEffect(() => {
        if (!persistState || !storageKey || typeof window === 'undefined') {
            return;
        }
        if (hasRestoredRef.current) {
            return;
        }
        hasRestoredRef.current = true;

        try {
            const savedOption = window.localStorage.getItem(storageKey);
            if (!savedOption) return;
            const isValidOption = options.some((option) => option.id === savedOption);
            if (isValidOption && savedOption !== activeOption) {
                onChange(savedOption);
            }
        } catch (error) {
            console.warn('Не удалось восстановить состояние ToggleGroup:', error);
        }
    }, [persistState, storageKey, options, activeOption, onChange]);

    // Сохраняем текущее состояние в localStorage
    useEffect(() => {
        if (!persistState || !storageKey || typeof window === 'undefined') {
            return;
        }
        try {
            window.localStorage.setItem(storageKey, activeOption);
        } catch (error) {
            console.warn('Не удалось сохранить состояние ToggleGroup:', error);
        }
    }, [persistState, storageKey, activeOption]);

    // Поддержка клика по любой области ToggleGroup:
    // выбираем ближайшую кнопку к месту клика
    const handleContainerClick = (event: React.MouseEvent<HTMLDivElement>) => {
        const clickedButton = (event.target as HTMLElement).closest('button[data-highlight-id]');
        const clickedOptionId = clickedButton?.getAttribute('data-highlight-id');

        if (toggleOnActiveClick && clickedOptionId && clickedOptionId === activeOption && options.length === 2) {
            const nextOption = options.find((option) => option.id !== activeOption);
            if (nextOption) {
                onChange(nextOption.id);
            }
            return;
        }

        if (clickedButton) {
            return;
        }

        const container = containerRef.current;
        if (!container) {
            return;
        }

        const buttons = Array.from(
            container.querySelectorAll<HTMLButtonElement>('button[data-highlight-id]')
        );
        if (buttons.length === 0) {
            return;
        }

        const clickX = event.clientX;
        let nearestButton: HTMLButtonElement | null = null;
        let nearestDistance = Number.POSITIVE_INFINITY;

        buttons.forEach((button) => {
            const rect = button.getBoundingClientRect();
            const centerX = rect.left + rect.width / 2;
            const distance = Math.abs(clickX - centerX);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearestButton = button;
            }
        });

        const optionId = nearestButton?.dataset.highlightId;
        if (optionId && optionId !== activeOption) {
            onChange(optionId);
        }
    };

    const handleKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
        const currentButton = (event.target as HTMLElement)
            .closest<HTMLButtonElement>('button[data-highlight-id]');
        if (!currentButton) {
            return;
        }

        const buttons = Array.from(
            event.currentTarget.querySelectorAll<HTMLButtonElement>(
                'button[data-highlight-id]:not(:disabled)'
            )
        );
        const currentIndex = buttons.indexOf(currentButton);
        if (currentIndex < 0 || buttons.length === 0) {
            return;
        }

        let nextIndex: number | null = null;
        if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
            nextIndex = (currentIndex + 1) % buttons.length;
        } else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
            nextIndex = (currentIndex - 1 + buttons.length) % buttons.length;
        } else if (event.key === 'Home') {
            nextIndex = 0;
        } else if (event.key === 'End') {
            nextIndex = buttons.length - 1;
        }

        if (nextIndex === null) {
            return;
        }

        event.preventDefault();
        const nextButton = buttons[nextIndex];
        nextButton.focus();
        const nextOptionId = nextButton.dataset.highlightId;
        if (nextOptionId && nextOptionId !== activeOption) {
            onChange(nextOptionId);
        }
    };

    // Определяем классы для варианта и размера
    const variantClass = {
        default: styles.toggleGroupDefault,
        pills: styles.toggleGroupPills,
        underline: styles.toggleGroupUnderline,
    }[variant];

    const sizeClass = {
        sm: styles.toggleGroupSm,
        md: styles.toggleGroupMd,
        lg: styles.toggleGroupLg,
    }[size];

    // Класс для отключения hover
    const hoverClass = noHover ? styles.toggleGroupNoHover : '';

    return (
        <div
            ref={containerRef}
            className={`${styles.toggleGroup} ${variantClass} ${sizeClass} ${hoverClass} ${className || ''}`}
            role={semanticRole}
            aria-label={ariaLabel}
            onClick={handleContainerClick}
            onKeyDown={handleKeyDown}
        >
            <ToggleHighlight style={highlightStyle} />
            {options.map((option) => (
                <ToggleButton
                    key={option.id}
                    id={option.id}
                    elementId={option.elementId}
                    ariaControls={option.ariaControls}
                    semanticRole={semanticRole === 'tablist' ? 'tab' : 'radio'}
                    label={option.label}
                    icon={option.icon}
                    iconOnly={option.iconOnly}
                    isActive={activeOption === option.id}
                    tabIndex={activeOption === option.id ? 0 : -1}
                    onClick={() => onChange(option.id)}
                />
            ))}
        </div>
    );
};

export default ToggleGroup;
