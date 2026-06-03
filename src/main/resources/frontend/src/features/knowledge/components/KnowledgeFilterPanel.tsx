import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../components/table-toolbar';
import { DateFilter, RequirementTypeFilter, SortBy, SortDirection, TypeFilter } from '../types';

interface KnowledgeFilterPanelProps {
  typeFilter: TypeFilter;
  requirementTypeFilter: RequirementTypeFilter;
  dateFilter: DateFilter;
  statusFilter: string;
  sortBy: SortBy;
  sortDirection: SortDirection;
  onTypeFilterChange: (value: TypeFilter) => void;
  onRequirementTypeFilterChange: (value: RequirementTypeFilter) => void;
  onDateFilterChange: (value: DateFilter) => void;
  onStatusFilterChange: (value: string) => void;
  onSortByChange: (value: SortBy) => void;
  onSortDirectionChange: (value: SortDirection) => void;
}

const STATUS_OPTIONS = [
  { value: 'SUCCESS', label: 'Готово' },
  { value: 'INDEXING', label: 'Индексация' },
  { value: 'FAILED', label: 'Ошибка' },
  { value: 'PENDING', label: 'Ожидание' },
];

const REQUIREMENT_TYPE_OPTIONS: { value: RequirementTypeFilter; label: string }[] = [
  { value: 'FUNCTIONAL', label: 'Функциональные' },
  { value: 'NON_FUNCTIONAL', label: 'Нефункциональные' },
  { value: 'BUSINESS_RULE', label: 'Бизнес-правила' },
  { value: 'CONSTRAINT', label: 'Ограничения' },
  { value: 'SECURITY', label: 'Безопасность' },
  { value: 'PERFORMANCE', label: 'Производительность' },
  { value: 'USABILITY', label: 'Юзабилити' },
  { value: 'AVAILABILITY', label: 'Доступность' },
  { value: 'UNCLASSIFIED', label: 'Без классификации' },
];

export const KnowledgeFilterPanel: React.FC<KnowledgeFilterPanelProps> = ({
  typeFilter,
  requirementTypeFilter,
  dateFilter,
  statusFilter,
  sortBy,
  sortDirection,
  onTypeFilterChange,
  onRequirementTypeFilterChange,
  onDateFilterChange,
  onStatusFilterChange,
  onSortByChange,
  onSortDirectionChange,
}) => (
  <FilterControlsPanel>
    <FilterField label="Тип">
      <FilterSelect
        value={typeFilter}
        onChange={e => onTypeFilterChange(e.target.value as TypeFilter)}
      >
        <option value="ALL">Все типы</option>
        <option value="page">Страницы</option>
        <option value="file">Файлы</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Тип требования" wide>
      <FilterSelect
        value={requirementTypeFilter}
        onChange={e => onRequirementTypeFilterChange(e.target.value as RequirementTypeFilter)}
      >
        <option value="ALL">Все требования</option>
        {REQUIREMENT_TYPE_OPTIONS.map(option => (
          <option key={option.value} value={option.value}>{option.label}</option>
        ))}
      </FilterSelect>
    </FilterField>

    <FilterField label="Период" wide>
      <FilterSelect
        value={dateFilter}
        onChange={e => onDateFilterChange(e.target.value as DateFilter)}
      >
        <option value="ALL">За все время</option>
        <option value="today">Сегодня</option>
        <option value="7days">За последние 7 дней</option>
        <option value="30days">За последние 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Статус">
      <FilterSelect
        value={statusFilter}
        onChange={e => onStatusFilterChange(e.target.value)}
      >
        <option value="ALL">Все статусы</option>
        {STATUS_OPTIONS.map(option => (
          <option key={option.value} value={option.value}>{option.label}</option>
        ))}
      </FilterSelect>
    </FilterField>

    <FilterField label="Сортировка">
      <FilterSelect
        value={sortBy}
        onChange={e => onSortByChange(e.target.value as SortBy)}
      >
        <option value="title">Название</option>
        <option value="size">Размер</option>
        <option value="date">Дата изменения</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Направление" wide>
      <FilterSelect
        value={sortDirection}
        onChange={e => onSortDirectionChange(e.target.value as SortDirection)}
      >
        <option value="asc">По возрастанию</option>
        <option value="desc">По убыванию</option>
      </FilterSelect>
    </FilterField>
  </FilterControlsPanel>
);
