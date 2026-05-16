import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../components/table-toolbar';
import { PlanStatus, PlanStatusLabels, PlanType, PlanTypeLabels } from '../types';

export interface TestPlanFilters {
  status: string | null;
  type: string | null;
  createdBy: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  lastRunAt: string | null;
  testCaseCount: string | null;
  estimatedDuration: string | null;
  tags: string | null;
}

interface TestPlansFilterPanelProps {
  filters: TestPlanFilters;
  createdByOptions: string[];
  tagOptions: string[];
  onFilterChange: (key: keyof TestPlanFilters, value: string | null) => void;
}

export const TestPlansFilterPanel: React.FC<TestPlansFilterPanelProps> = ({
  filters,
  createdByOptions,
  tagOptions,
  onFilterChange,
}) => (
  <FilterControlsPanel>
    <FilterField label="Статус" wide>
      <FilterSelect
        value={filters.status ?? ''}
        onChange={e => onFilterChange('status', e.target.value || null)}
      >
        <option value="">Все статусы</option>
        <option value={PlanStatus.DRAFT}>{PlanStatusLabels[PlanStatus.DRAFT]}</option>
        <option value={PlanStatus.ACTIVE}>{PlanStatusLabels[PlanStatus.ACTIVE]}</option>
        <option value={PlanStatus.IN_PROGRESS}>{PlanStatusLabels[PlanStatus.IN_PROGRESS]}</option>
        <option value={PlanStatus.COMPLETED}>{PlanStatusLabels[PlanStatus.COMPLETED]}</option>
        <option value={PlanStatus.ARCHIVED}>{PlanStatusLabels[PlanStatus.ARCHIVED]}</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Тип" wide>
      <FilterSelect
        value={filters.type ?? ''}
        onChange={e => onFilterChange('type', e.target.value || null)}
      >
        <option value="">Все типы</option>
        <option value={PlanType.FUNCTIONAL}>{PlanTypeLabels[PlanType.FUNCTIONAL]}</option>
        <option value={PlanType.REGRESSION}>{PlanTypeLabels[PlanType.REGRESSION]}</option>
        <option value={PlanType.SMOKE}>{PlanTypeLabels[PlanType.SMOKE]}</option>
        <option value={PlanType.INTEGRATION}>{PlanTypeLabels[PlanType.INTEGRATION]}</option>
        <option value={PlanType.E2E}>{PlanTypeLabels[PlanType.E2E]}</option>
        <option value={PlanType.PERFORMANCE}>{PlanTypeLabels[PlanType.PERFORMANCE]}</option>
        <option value={PlanType.SECURITY}>{PlanTypeLabels[PlanType.SECURITY]}</option>
        <option value={PlanType.ACCEPTANCE}>{PlanTypeLabels[PlanType.ACCEPTANCE]}</option>
        <option value={PlanType.EXPLORATORY}>{PlanTypeLabels[PlanType.EXPLORATORY]}</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Автор" wide>
      <FilterSelect
        value={filters.createdBy ?? ''}
        onChange={e => onFilterChange('createdBy', e.target.value || null)}
      >
        <option value="">Все авторы</option>
        {createdByOptions.map(author => (
          <option key={author} value={author}>{author}</option>
        ))}
      </FilterSelect>
    </FilterField>

    <FilterField label="Создан">
      <FilterSelect
        value={filters.createdAt ?? ''}
        onChange={e => onFilterChange('createdAt', e.target.value || null)}
      >
        <option value="">Любая дата</option>
        <option value="today">Сегодня</option>
        <option value="last7">За 7 дней</option>
        <option value="last30">За 30 дней</option>
        <option value="older30">Старше 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Обновлён">
      <FilterSelect
        value={filters.updatedAt ?? ''}
        onChange={e => onFilterChange('updatedAt', e.target.value || null)}
      >
        <option value="">Любая дата</option>
        <option value="today">Сегодня</option>
        <option value="last7">За 7 дней</option>
        <option value="last30">За 30 дней</option>
        <option value="older30">Старше 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Последний прогон" wide>
      <FilterSelect
        value={filters.lastRunAt ?? ''}
        onChange={e => onFilterChange('lastRunAt', e.target.value || null)}
      >
        <option value="">Любая дата</option>
        <option value="never">Не запускался</option>
        <option value="today">Сегодня</option>
        <option value="last7">За 7 дней</option>
        <option value="last30">За 30 дней</option>
        <option value="older30">Старше 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Тест-кейсы">
      <FilterSelect
        value={filters.testCaseCount ?? ''}
        onChange={e => onFilterChange('testCaseCount', e.target.value || null)}
      >
        <option value="">Любое число</option>
        <option value="none">Без тест-кейсов</option>
        <option value="1-10">1-10</option>
        <option value="11-50">11-50</option>
        <option value="51plus">51+</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Длительность" wide>
      <FilterSelect
        value={filters.estimatedDuration ?? ''}
        onChange={e => onFilterChange('estimatedDuration', e.target.value || null)}
      >
        <option value="">Любая длительность</option>
        <option value="none">Не задана</option>
        <option value="under30">До 30 мин</option>
        <option value="30-120">30-120 мин</option>
        <option value="over120">Больше 120 мин</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Тег" wide>
      <FilterSelect
        value={filters.tags ?? ''}
        onChange={e => onFilterChange('tags', e.target.value || null)}
      >
        <option value="">Все теги</option>
        <option value="withoutTags">Без тегов</option>
        {tagOptions.map(tag => (
          <option key={tag} value={tag}>{tag}</option>
        ))}
      </FilterSelect>
    </FilterField>
  </FilterControlsPanel>
);
