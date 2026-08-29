import React, { useMemo } from 'react';
import {
  OptionMenuItem,
  OptionMenuPanel,
  OptionMenuStatePill,
  type OptionMenuOption,
} from '../../option-menu';
import { TableFilterControl } from './TableFilterControl';

export type TableOptionFilterOption = OptionMenuOption;

export interface TableOptionFilterControlProps {
  label: string;
  value?: string | null;
  values?: readonly string[];
  multiple?: boolean;
  options: readonly TableOptionFilterOption[];
  badgeCount?: number;
  onChange?: (value: string | null) => void;
  onValuesChange?: (values: string[]) => void;
  ariaLabel?: string;
  popoverLabel?: string;
  panelLabel?: string;
  allOptionsLabel?: string;
  selectionMode?: 'include' | 'exclude';
  onSelectionModeChange?: (mode: 'include' | 'exclude') => void;
  selectionModeLabel?: string;
}

/** Compact single- or multi-choice filter for shared table toolbars. */
export const TableOptionFilterControl: React.FC<
TableOptionFilterControlProps
> = ({
  label,
  value = null,
  values = [],
  multiple = false,
  options,
  badgeCount,
  onChange,
  onValuesChange,
  ariaLabel = `Фильтр по ${label.toLocaleLowerCase('ru-RU')}`,
  popoverLabel = `Выбор: ${label.toLocaleLowerCase('ru-RU')}`,
  panelLabel = label,
  allOptionsLabel = 'Все значения',
  selectionMode = 'include',
  onSelectionModeChange,
  selectionModeLabel = 'Исключать выбранные',
}) => {
  const selectedValues = useMemo(
    () => multiple ? [...new Set(values)] : value == null ? [] : [value],
    [multiple, value, values],
  );
  const selectedValueSet = useMemo(
    () => new Set(selectedValues),
    [selectedValues],
  );
  const activeOptions = useMemo(
    () => options.filter(option => selectedValueSet.has(option.value)),
    [options, selectedValueSet],
  );
  const active = activeOptions.length > 0;
  const valueLabel = selectionMode === 'exclude' && active
    ? `Исключено: ${activeOptions.length}`
    : activeOptions.length === 1
      ? activeOptions[0]?.label
      : activeOptions.length > 1
        ? `Выбрано: ${activeOptions.length}`
        : undefined;
  const inferredBadgeCount = activeOptions.every(option => (
    option.count != null
  ))
    ? activeOptions.reduce((total, option) => total + (option.count ?? 0), 0)
    : activeOptions.length;
  const clearSelection = () => {
    if (multiple) {
      onValuesChange?.([]);
    } else {
      onChange?.(null);
    }
    onSelectionModeChange?.('include');
  };

  return (
    <TableFilterControl
      label={label}
      valueLabel={valueLabel}
      emptyValueLabel={allOptionsLabel}
      active={active}
      badgeCount={badgeCount ?? inferredBadgeCount}
      onClear={clearSelection}
      clearVariant="badge"
      ariaLabel={ariaLabel}
      popoverLabel={popoverLabel}
    >
      {close => (
        <OptionMenuPanel
          label={panelLabel}
          ariaLabel={popoverLabel}
          options={options}
          selectedValues={selectedValues}
          selectionRole={multiple ? 'checkbox' : 'radio'}
          optionsRole={multiple ? 'group' : 'radiogroup'}
          resetLabel={allOptionsLabel}
          resetSelected={!active}
          onReset={() => {
            if (active) clearSelection();
            close();
          }}
          beforeOptions={multiple && onSelectionModeChange ? (
            <OptionMenuItem
              role="switch"
              label={selectionModeLabel}
              checked={selectionMode === 'exclude'}
              meta={(
                <OptionMenuStatePill
                  enabled={selectionMode === 'exclude'}
                />
              )}
              onClick={() => onSelectionModeChange(
                selectionMode === 'exclude' ? 'include' : 'exclude',
              )}
            />
          ) : undefined}
          onSelect={(optionValue) => {
            const isSelected = selectedValueSet.has(optionValue);
            if (multiple) {
              onValuesChange?.(isSelected
                ? selectedValues.filter(value => value !== optionValue)
                : [...selectedValues, optionValue]);
              return;
            }
            if (!isSelected) onChange?.(optionValue);
            close();
          }}
        />
      )}
    </TableFilterControl>
  );
};
