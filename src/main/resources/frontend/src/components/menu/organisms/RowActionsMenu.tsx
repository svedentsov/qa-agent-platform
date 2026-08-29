import React from 'react';
import { MoreVertical, Pencil, Trash2, Copy } from 'lucide-react';
import { DropdownMenu } from '../molecules';
import type { DropdownItem } from '../molecules';
import styles from '../styles/Menu.module.css';

export interface RowActionItem {
  /** Уникальный ключ (автогенерируется из label если не указан) */
  key?: string;
  /** Текст пункта */
  label: string;
  /** Иконка */
  icon?: React.ReactNode;
  /** Обработчик клика */
  onClick?: () => void;
  /** Вариант отображения */
  variant?: 'default' | 'danger' | 'primary';
  /** Отключён ли пункт */
  disabled?: boolean;
  /** Тип: item или divider */
  type?: 'item' | 'divider';
  /** @deprecated Используйте variant: 'danger' */
  danger?: boolean;
}

export interface RowActionsMenuProps {
  /** Callback для редактирования */
  onEdit?: () => void;
  /** Callback для клонирования */
  onClone?: () => void;
  /** Callback для удаления */
  onDelete?: () => void;
  /** Отключено ли редактирование */
  editDisabled?: boolean;
  /** Отключено ли удаление */
  deleteDisabled?: boolean;
  /** Кастомные пункты меню (заменяют стандартные) */
  items?: RowActionItem[];
  /** Идёт ли процесс детализации */
  isDetailing?: boolean;
  /** Дополнительный className */
  className?: string;
  /** Доступное имя кнопки для конкретной строки */
  triggerAriaLabel?: string;
}

/**
 * Организм: Меню действий строки таблицы
 * Специализированный компонент для таблиц с типовыми действиями
 * Кнопка скрыта по умолчанию и показывается при наведении на строку
 */
export const RowActionsMenu: React.FC<RowActionsMenuProps> = ({
  onEdit,
  onClone,
  onDelete,
  editDisabled = false,
  deleteDisabled = false,
  items: customItems,
  className,
  triggerAriaLabel = 'Действия',
}) => {
  // Стандартные пункты меню
  const defaultItems: DropdownItem[] = [
    {
      key: 'edit',
      label: 'Редактировать',
      icon: <Pencil size={16} />,
      onClick: onEdit,
      disabled: editDisabled,
    },
    ...(onClone
      ? [{
          key: 'clone',
          label: 'Клонировать',
          icon: <Copy size={16} />,
          onClick: onClone,
        }]
      : []),
    {
      key: 'delete',
      label: 'Удалить',
      icon: <Trash2 size={16} />,
      onClick: onDelete,
      variant: 'danger' as const,
      disabled: deleteDisabled,
    },
  ];

  // Преобразование кастомных items в формат DropdownItem
  const convertedCustomItems: DropdownItem[] | undefined = customItems?.map((item, index) => {
    // Обработка разделителя
    if (item.label === '-' || item.type === 'divider') {
      return {
        key: `divider-${index}`,
        label: '',
        type: 'divider' as const,
      };
    }
    
    // Преобразование danger в variant
    const variant = item.danger ? 'danger' as const : item.variant;
    
    return {
      key: item.key || `item-${index}-${item.label}`,
      label: item.label,
      icon: item.icon,
      onClick: item.onClick,
      variant,
      disabled: item.disabled,
      type: 'item' as const,
    };
  });

  const menuItems = convertedCustomItems || defaultItems;

  return (
    <div className={`${styles.rowActionsMenu} ${className || ''}`}>
      <DropdownMenu
        items={menuItems}
        triggerIcon={<MoreVertical size={16} />}
        minWidth={160}
        triggerAriaLabel={triggerAriaLabel}
      />
    </div>
  );
};

export default RowActionsMenu;
