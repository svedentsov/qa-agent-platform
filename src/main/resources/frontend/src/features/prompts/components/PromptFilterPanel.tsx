import React from 'react';
import { FilterControlsPanel, FilterField, FilterSelect } from '../../../components/table-toolbar';
import { PromptCategory } from '../types';

export type PromptQuickFilter = 'all' | 'popular' | 'recent' | 'withVariables' | 'withoutVariables';

interface PromptFilterPanelProps {
  categories: PromptCategory[];
  categoryFilter: string;
  quickFilter: PromptQuickFilter;
  onCategoryChange: (categoryId: string) => void;
  onQuickFilterChange: (filter: PromptQuickFilter) => void;
}

export const PromptFilterPanel: React.FC<PromptFilterPanelProps> = ({
  categories,
  categoryFilter,
  quickFilter,
  onCategoryChange,
  onQuickFilterChange,
}) => (
  <FilterControlsPanel>
    <FilterField label="Категория" wide>
      <FilterSelect
        value={categoryFilter}
        onChange={e => onCategoryChange(e.target.value)}
      >
        <option value="ALL">Все категории</option>
        {categories.map(category => (
          <option key={category.id} value={category.id}>{category.name}</option>
        ))}
      </FilterSelect>
    </FilterField>

    <FilterField label="Быстрый фильтр" wide>
      <FilterSelect
        value={quickFilter}
        onChange={e => onQuickFilterChange(e.target.value as PromptQuickFilter)}
      >
        <option value="all">Все промпты</option>
        <option value="popular">Популярные</option>
        <option value="recent">Недавние</option>
        <option value="withVariables">С переменными</option>
        <option value="withoutVariables">Без переменных</option>
      </FilterSelect>
    </FilterField>
  </FilterControlsPanel>
);
