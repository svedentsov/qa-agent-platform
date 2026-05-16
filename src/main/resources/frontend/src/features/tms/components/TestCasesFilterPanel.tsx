import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../components/table-toolbar';

export interface TestCasesFilters {
  type: string | null;
  priority: string | null;
  status: string | null;
  createdBy: string | null;
  updatedBy: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  steps: string | null;
  progress: string | null;
  tokens: string | null;
  generationDuration: string | null;
}

interface TestCasesFilterPanelProps {
  filters: TestCasesFilters;
  createdByOptions: string[];
  updatedByOptions: string[];
  onFilterChange: (key: keyof TestCasesFilters, value: string | null) => void;
}

export const TestCasesFilterPanel: React.FC<TestCasesFilterPanelProps> = ({
  filters,
  createdByOptions,
  updatedByOptions,
  onFilterChange,
}) => (
  <FilterControlsPanel>
    <FilterField label="Тип">
      <FilterSelect
        value={filters.type ?? ''}
        onChange={e => onFilterChange('type', e.target.value || null)}
      >
        <option value="">Все типы</option>
        <option value="POSITIVE">Позитивный</option>
        <option value="NEGATIVE">Негативный</option>
        <option value="EDGE_CASE">Граничный</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Приоритет">
      <FilterSelect
        value={filters.priority ?? ''}
        onChange={e => onFilterChange('priority', e.target.value || null)}
      >
        <option value="">Все приоритеты</option>
        <option value="HIGH">Высокий</option>
        <option value="MEDIUM">Средний</option>
        <option value="LOW">Низкий</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Статус" wide>
      <FilterSelect
        value={filters.status ?? ''}
        onChange={e => onFilterChange('status', e.target.value || null)}
      >
        <option value="">Все статусы</option>
        <option value="DRAFT">Черновик</option>
        <option value="DETAILING">Детализация</option>
        <option value="EDITING">В работе</option>
        <option value="PENDING_APPROVAL">На ревью</option>
        <option value="APPROVED">Одобрен</option>
        <option value="ACTIVE">Активен</option>
        <option value="ARCHIVED">Архивирован</option>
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

    <FilterField label="Обновил" wide>
      <FilterSelect
        value={filters.updatedBy ?? ''}
        onChange={e => onFilterChange('updatedBy', e.target.value || null)}
      >
        <option value="">Все пользователи</option>
        {updatedByOptions.map(author => (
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

    <FilterField label="Шаги">
      <FilterSelect
        value={filters.steps ?? ''}
        onChange={e => onFilterChange('steps', e.target.value || null)}
      >
        <option value="">Любое число</option>
        <option value="none">Без шагов</option>
        <option value="has">Есть шаги</option>
        <option value="1-3">1-3 шага</option>
        <option value="4plus">4+ шага</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Прогресс">
      <FilterSelect
        value={filters.progress ?? ''}
        onChange={e => onFilterChange('progress', e.target.value || null)}
      >
        <option value="">Любой прогресс</option>
        <option value="notStarted">0%</option>
        <option value="inProgress">1-99%</option>
        <option value="complete">100%</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Токены">
      <FilterSelect
        value={filters.tokens ?? ''}
        onChange={e => onFilterChange('tokens', e.target.value || null)}
      >
        <option value="">Любые токены</option>
        <option value="withTokens">Есть токены</option>
        <option value="withoutTokens">Без токенов</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Генерация" wide>
      <FilterSelect
        value={filters.generationDuration ?? ''}
        onChange={e => onFilterChange('generationDuration', e.target.value || null)}
      >
        <option value="">Любое время</option>
        <option value="withDuration">Есть время генерации</option>
        <option value="withoutDuration">Без времени генерации</option>
      </FilterSelect>
    </FilterField>
  </FilterControlsPanel>
);
