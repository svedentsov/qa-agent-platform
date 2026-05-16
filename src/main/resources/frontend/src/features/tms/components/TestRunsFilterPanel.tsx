import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../components/table-toolbar';
import { RunStatus, RunStatusLabels } from '../types';

export interface TestRunFilters {
  status: string | null;
  environment: string | null;
  createdBy: string | null;
  createdAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  totalCases: string | null;
  progress: string | null;
  passRate: string | null;
  failures: string | null;
}

interface TestRunsFilterPanelProps {
  filters: TestRunFilters;
  environmentOptions: string[];
  createdByOptions: string[];
  onFilterChange: (key: keyof TestRunFilters, value: string | null) => void;
}

export const TestRunsFilterPanel: React.FC<TestRunsFilterPanelProps> = ({
  filters,
  environmentOptions,
  createdByOptions,
  onFilterChange,
}) => (
  <FilterControlsPanel>
    <FilterField label="Статус" wide>
      <FilterSelect
        value={filters.status ?? ''}
        onChange={e => onFilterChange('status', e.target.value || null)}
      >
        <option value="">Все статусы</option>
        <option value={RunStatus.PLANNED}>{RunStatusLabels[RunStatus.PLANNED]}</option>
        <option value={RunStatus.IN_PROGRESS}>{RunStatusLabels[RunStatus.IN_PROGRESS]}</option>
        <option value={RunStatus.COMPLETED}>{RunStatusLabels[RunStatus.COMPLETED]}</option>
        <option value={RunStatus.CANCELLED}>{RunStatusLabels[RunStatus.CANCELLED]}</option>
        <option value={RunStatus.PAUSED}>{RunStatusLabels[RunStatus.PAUSED]}</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Окружение" wide>
      <FilterSelect
        value={filters.environment ?? ''}
        onChange={e => onFilterChange('environment', e.target.value || null)}
      >
        <option value="">Все окружения</option>
        {environmentOptions.map(environment => (
          <option key={environment} value={environment}>{environment}</option>
        ))}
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

    <FilterField label="Старт">
      <FilterSelect
        value={filters.startedAt ?? ''}
        onChange={e => onFilterChange('startedAt', e.target.value || null)}
      >
        <option value="">Любая дата</option>
        <option value="today">Сегодня</option>
        <option value="last7">За 7 дней</option>
        <option value="last30">За 30 дней</option>
        <option value="older30">Старше 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Завершён">
      <FilterSelect
        value={filters.completedAt ?? ''}
        onChange={e => onFilterChange('completedAt', e.target.value || null)}
      >
        <option value="">Любая дата</option>
        <option value="today">Сегодня</option>
        <option value="last7">За 7 дней</option>
        <option value="last30">За 30 дней</option>
        <option value="older30">Старше 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Тесты">
      <FilterSelect
        value={filters.totalCases ?? ''}
        onChange={e => onFilterChange('totalCases', e.target.value || null)}
      >
        <option value="">Любое число</option>
        <option value="none">Без тестов</option>
        <option value="1-10">1-10</option>
        <option value="11-50">11-50</option>
        <option value="51plus">51+</option>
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

    <FilterField label="Pass Rate">
      <FilterSelect
        value={filters.passRate ?? ''}
        onChange={e => onFilterChange('passRate', e.target.value || null)}
      >
        <option value="">Любой Pass Rate</option>
        <option value="zero">0%</option>
        <option value="under50">Меньше 50%</option>
        <option value="50-79">50-79%</option>
        <option value="80plus">80%+</option>
        <option value="perfect">100%</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Падения">
      <FilterSelect
        value={filters.failures ?? ''}
        onChange={e => onFilterChange('failures', e.target.value || null)}
      >
        <option value="">Любое число</option>
        <option value="withFailures">Есть падения</option>
        <option value="withoutFailures">Без падений</option>
      </FilterSelect>
    </FilterField>
  </FilterControlsPanel>
);
