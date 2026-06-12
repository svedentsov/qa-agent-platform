import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../../components/table-toolbar';
import { RequirementWorkflowStatuses, getRequirementStatusLabel } from '../../api/requirementsApi';

export interface TraceabilityFilters {
  status: string | null;
  type: string | null;
  priority: string | null;
  coverage: string | null;
  links: string | null;
  sourceType: string | null;
  createdBy: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  approvedAt: string | null;
  confidence: string | null;
}

interface TraceabilityFilterPanelProps {
  filters: TraceabilityFilters;
  createdByOptions: string[];
  onFilterChange: (key: keyof TraceabilityFilters, value: string | null) => void;
}

export const TraceabilityFilterPanel: React.FC<TraceabilityFilterPanelProps> = ({
  filters,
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
        {RequirementWorkflowStatuses.map(status => (
          <option key={status} value={status}>{getRequirementStatusLabel(status)}</option>
        ))}
      </FilterSelect>
    </FilterField>

    <FilterField label="Тип" wide>
      <FilterSelect
        value={filters.type ?? ''}
        onChange={e => onFilterChange('type', e.target.value || null)}
      >
        <option value="">Все типы</option>
        <option value="FUNCTIONAL">Функциональный</option>
        <option value="NON_FUNCTIONAL">Нефункциональный</option>
        <option value="BUSINESS_RULE">Бизнес-правило</option>
        <option value="CONSTRAINT">Ограничение</option>
        <option value="SECURITY">Безопасность</option>
        <option value="PERFORMANCE">Производительность</option>
        <option value="USABILITY">Юзабилити</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Приоритет" wide>
      <FilterSelect
        value={filters.priority ?? ''}
        onChange={e => onFilterChange('priority', e.target.value || null)}
      >
        <option value="">Все приоритеты</option>
        <option value="CRITICAL">Критический</option>
        <option value="HIGH">Высокий</option>
        <option value="MEDIUM">Средний</option>
        <option value="LOW">Низкий</option>
        <option value="OPTIONAL">Опциональный</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Покрытие">
      <FilterSelect
        value={filters.coverage ?? ''}
        onChange={e => onFilterChange('coverage', e.target.value || null)}
      >
        <option value="">Любое покрытие</option>
        <option value="none">Нет покрытия</option>
        <option value="under50">Меньше 50%</option>
        <option value="50-79">50-79%</option>
        <option value="80plus">80%+</option>
        <option value="full">100%</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Связи">
      <FilterSelect
        value={filters.links ?? ''}
        onChange={e => onFilterChange('links', e.target.value || null)}
      >
        <option value="">Любое число</option>
        <option value="none">Без связей</option>
        <option value="one">1 связь</option>
        <option value="2-5">2-5</option>
        <option value="6plus">6+</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Источник" wide>
      <FilterSelect
        value={filters.sourceType ?? ''}
        onChange={e => onFilterChange('sourceType', e.target.value || null)}
      >
        <option value="">Все источники</option>
        <option value="MANUAL">Вручную</option>
        <option value="FILE">Файл</option>
        <option value="KNOWLEDGE_BASE">База знаний</option>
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

    <FilterField label="Утверждён">
      <FilterSelect
        value={filters.approvedAt ?? ''}
        onChange={e => onFilterChange('approvedAt', e.target.value || null)}
      >
        <option value="">Любая дата</option>
        <option value="notApproved">Не утверждён</option>
        <option value="today">Сегодня</option>
        <option value="last7">За 7 дней</option>
        <option value="last30">За 30 дней</option>
        <option value="older30">Старше 30 дней</option>
      </FilterSelect>
    </FilterField>

    <FilterField label="Уверенность" wide>
      <FilterSelect
        value={filters.confidence ?? ''}
        onChange={e => onFilterChange('confidence', e.target.value || null)}
      >
        <option value="">Любая уверенность</option>
        <option value="notSet">Не задана</option>
        <option value="under50">Меньше 50%</option>
        <option value="50-79">50-79%</option>
        <option value="80plus">80%+</option>
      </FilterSelect>
    </FilterField>
  </FilterControlsPanel>
);
