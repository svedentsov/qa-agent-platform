import { LayoutGrid, List, RotateCcw, SlidersHorizontal } from 'lucide-react';
import { Checkbox, SearchInput, Select, Tabs } from '../../../../components';
import { ScenarioCatalogSummary, ScenarioColumnSettings, ScenarioOption } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

interface ScenarioCatalogToolbarProps {
  summary?: ScenarioCatalogSummary;
  query: string;
  tab: string;
  checkType: string;
  confidence: string;
  duplicates: string;
  coverage: string;
  cost: string;
  manualApproval: string;
  sort: string;
  viewMode: 'list' | 'grid';
  checkTypes: ScenarioOption[];
  columns: ScenarioColumnSettings;
  columnsOpen: boolean;
  onQueryChange: (value: string) => void;
  onTabChange: (value: string) => void;
  onCheckTypeChange: (value: string) => void;
  onConfidenceChange: (value: string) => void;
  onDuplicatesChange: (value: string) => void;
  onCoverageChange: (value: string) => void;
  onCostChange: (value: string) => void;
  onManualApprovalChange: (value: string) => void;
  onSortChange: (value: string) => void;
  onViewModeChange: (value: 'list' | 'grid') => void;
  onColumnsOpenChange: (value: boolean) => void;
  onColumnToggle: (key: keyof ScenarioColumnSettings) => void;
  onColumnsReset: () => void;
  onReset: () => void;
}

const tabs = [
  ['generated', 'Сгенерированные', 'generated'],
  ['draft', 'Черновик', 'draft'],
  ['favorite', 'Избранное', 'favorite'],
  ['archived', 'Архив', 'archived'],
  ['approved', 'Утвержденные', 'approved'],
  ['published', 'Опубликованные', 'published'],
] as const;

export function ScenarioCatalogToolbar({
  summary,
  query,
  tab,
  checkType,
  confidence,
  duplicates,
  coverage,
  cost,
  manualApproval,
  sort,
  viewMode,
  checkTypes,
  columns,
  columnsOpen,
  onQueryChange,
  onTabChange,
  onCheckTypeChange,
  onConfidenceChange,
  onDuplicatesChange,
  onCoverageChange,
  onCostChange,
  onManualApprovalChange,
  onSortChange,
  onViewModeChange,
  onColumnsOpenChange,
  onColumnToggle,
  onColumnsReset,
  onReset,
}: ScenarioCatalogToolbarProps) {
  return (
    <section className={styles.toolbar} aria-label="Каталог сценариев">
      <Tabs
        className={styles.tabs}
        ariaLabel="Статус сценариев"
        tabs={tabs.map(([value, label, countKey]) => ({ id: value, label, count: summary?.[countKey] ?? 0 }))}
        activeTab={tab}
        onChange={onTabChange}
      />

      <div className={styles.toolbarMain}>
        <SearchInput wrapperClassName={styles.searchBox} value={query} onChange={onQueryChange} placeholder="Поиск сценариев..." aria-label="Поиск сценариев" />

        <Select
          className={styles.selectBox}
          value={checkType}
          aria-label="Тип проверки"
          onChange={(event) => onCheckTypeChange(event.currentTarget.value)}
          options={[{ value: 'all', label: 'Тип: все' }, ...checkTypes.map((type) => ({ value: type.value, label: type.label }))]}
        />

        <Select className={styles.compactSelect} value={confidence} aria-label="Уверенность" onChange={(event) => onConfidenceChange(event.currentTarget.value)} options={[
          { value: 'all', label: 'Уверенность: все' }, { value: 'high', label: 'Высокая' }, { value: 'medium', label: 'Средняя' }, { value: 'low', label: 'Низкая' },
        ]} />

        <Select className={styles.compactSelect} value={duplicates} aria-label="Дубликаты" onChange={(event) => onDuplicatesChange(event.currentTarget.value)} options={[
          { value: 'all', label: 'Дубликаты: все' }, { value: 'none', label: 'Нет' }, { value: 'possible', label: 'Похожие' }, { value: 'high', label: 'Высокий риск' },
        ]} />

        <Select className={styles.compactSelect} value={coverage} aria-label="Покрытие" onChange={(event) => onCoverageChange(event.currentTarget.value)} options={[
          { value: 'all', label: 'Покрытие: все' }, { value: 'positive', label: 'Прирост' }, { value: 'neutral', label: 'Нейтрально' }, { value: 'negative', label: 'Снижение' },
        ]} />

        <Select className={styles.compactSelect} value={cost} aria-label="Стоимость" onChange={(event) => onCostChange(event.currentTarget.value)} options={[
          { value: 'all', label: 'Стоимость: все' }, { value: 'low', label: 'Низкая' }, { value: 'medium', label: 'Средняя' }, { value: 'high', label: 'Высокая' },
        ]} />

        <Select className={styles.compactSelect} value={manualApproval} aria-label="Ручная проверка" onChange={(event) => onManualApprovalChange(event.currentTarget.value)} options={[
          { value: 'all', label: 'Ручная проверка: все' }, { value: 'yes', label: 'Требуется' }, { value: 'no', label: 'Не требуется' },
        ]} />
      </div>

      <div className={styles.toolbarFooter}>
        <Select className={styles.sortSelect} value={sort} aria-label="Сортировка сценариев" onChange={(event) => onSortChange(event.currentTarget.value)} options={[
          { value: 'relevance', label: 'Сортировка: релевантность' }, { value: 'confidence', label: 'Уверенность' }, { value: 'coverage', label: 'Покрытие' }, { value: 'cost', label: 'Стоимость' }, { value: 'createdAt', label: 'Дата создания' },
        ]} />
        <button className={styles.iconTextButton} type="button" onClick={onReset}>
          <RotateCcw size={15} />
          Сбросить
        </button>
        <div className={styles.columnSettingsWrap}>
          <button
            className={styles.iconTextButton}
            type="button"
            aria-expanded={columnsOpen}
            onClick={() => onColumnsOpenChange(!columnsOpen)}
          >
            <SlidersHorizontal size={15} />
            Настроить колонки
          </button>
          {columnsOpen && (
            <div className={styles.columnSettingsPopover}>
              <header>
                <strong>Колонки карточки</strong>
                <button type="button" onClick={onColumnsReset}>Сбросить</button>
              </header>
              {columnOptions.map((option) => (
                <Checkbox key={option.key} checked={columns[option.key]} onChange={() => onColumnToggle(option.key)}>
                  {option.label}
                </Checkbox>
              ))}
            </div>
          )}
        </div>
        <div className={styles.viewSwitch} aria-label="Режим просмотра">
          <button
            className={viewMode === 'list' ? styles.viewActive : ''}
            type="button"
            title="Список"
            onClick={() => onViewModeChange('list')}
          >
            <List size={17} />
          </button>
          <button
            className={viewMode === 'grid' ? styles.viewActive : ''}
            type="button"
            title="Плитка"
            onClick={() => onViewModeChange('grid')}
          >
            <LayoutGrid size={17} />
          </button>
        </div>
      </div>
    </section>
  );
}

const columnOptions: Array<{ key: keyof ScenarioColumnSettings; label: string }> = [
  { key: 'confidence', label: 'Уверенность' },
  { key: 'duplicates', label: 'Дубликаты' },
  { key: 'coverage', label: 'Покрытие' },
  { key: 'estimate', label: 'Стоимость и время' },
  { key: 'input', label: 'Входные данные' },
  { key: 'expected', label: 'Ожидаемый результат' },
  { key: 'metrics', label: 'Метрики' },
  { key: 'criteria', label: 'Критерии' },
  { key: 'tags', label: 'Теги' },
  { key: 'trace', label: 'Трассировка и ревью' },
];
