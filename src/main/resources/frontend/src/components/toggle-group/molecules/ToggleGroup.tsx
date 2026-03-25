import React, { FC, useRef, useEffect, useState } from 'react';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { ToggleButton, ToggleHighlight } from '../atoms';
import styles from '../styles/ToggleGroup.module.css';

export interface ToggleOption {
    /** Уникальный идентификатор опции */
    id: string;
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
}) => {
    const containerRef = useRef<HTMLDivElement>(null);
    const [highlightKey, setHighlightKey] = useState(0);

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
            role="radiogroup"
        >
            <ToggleHighlight style={highlightStyle} />
            {options.map((option) => (
                <ToggleButton
                    key={option.id}
                    id={option.id}
                    label={option.label}
                    icon={option.icon}
                    iconOnly={option.iconOnly}
                    isActive={activeOption === option.id}
                    onClick={() => onChange(option.id)}
                />
            ))}
        </div>
    );
};

export default ToggleGroup;