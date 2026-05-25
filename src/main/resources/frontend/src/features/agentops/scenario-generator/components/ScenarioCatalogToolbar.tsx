import { Filter, LayoutGrid, List, RotateCcw, Search, SlidersHorizontal } from 'lucide-react';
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
      <div className={styles.tabs}>
        {tabs.map(([value, label, countKey]) => (
          <button
            className={`${styles.tabButton} ${tab === value ? styles.tabActive : ''}`}
            key={value}
            type="button"
            onClick={() => onTabChange(value)}
          >
            {label}
            <span>{summary?.[countKey] ?? 0}</span>
          </button>
        ))}
      </div>

      <div className={styles.toolbarMain}>
        <label className={styles.searchBox}>
          <Search size={16} />
          <input
            value={query}
            onChange={(event) => onQueryChange(event.target.value)}
            placeholder="Поиск сценариев..."
          />
        </label>

        <label className={styles.selectBox}>
          <Filter size={15} />
          <select value={checkType} onChange={(event) => onCheckTypeChange(event.target.value)}>
            <option value="all">Тип: все</option>
            {checkTypes.map((type) => (
              <option key={type.value} value={type.value}>{type.label}</option>
            ))}
          </select>
        </label>

        <select className={styles.compactSelect} value={confidence} onChange={(event) => onConfidenceChange(event.target.value)}>
          <option value="all">Уверенность: все</option>
          <option value="high">Высокая</option>
          <option value="medium">Средняя</option>
          <option value="low">Низкая</option>
        </select>

        <select className={styles.compactSelect} value={duplicates} onChange={(event) => onDuplicatesChange(event.target.value)}>
          <option value="all">Дубликаты: все</option>
          <option value="none">Нет</option>
          <option value="possible">Похожие</option>
          <option value="high">Высокий риск</option>
        </select>

        <select className={styles.compactSelect} value={coverage} onChange={(event) => onCoverageChange(event.target.value)}>
          <option value="all">Покрытие: все</option>
          <option value="positive">Прирост</option>
          <option value="neutral">Нейтрально</option>
          <option value="negative">Снижение</option>
        </select>

        <select className={styles.compactSelect} value={cost} onChange={(event) => onCostChange(event.target.value)}>
          <option value="all">Стоимость: все</option>
          <option value="low">Низкая</option>
          <option value="medium">Средняя</option>
          <option value="high">Высокая</option>
        </select>

        <select className={styles.compactSelect} value={manualApproval} onChange={(event) => onManualApprovalChange(event.target.value)}>
          <option value="all">Ручная проверка: все</option>
          <option value="yes">Требуется</option>
          <option value="no">Не требуется</option>
        </select>
      </div>

      <div className={styles.toolbarFooter}>
        <select className={styles.sortSelect} value={sort} onChange={(event) => onSortChange(event.target.value)}>
          <option value="relevance">Сортировка: релевантность</option>
          <option value="confidence">Уверенность</option>
          <option value="coverage">Покрытие</option>
          <option value="cost">Стоимость</option>
          <option value="createdAt">Дата создания</option>
        </select>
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
                <label key={option.key}>
                  <input
                    type="checkbox"
                    checked={columns[option.key]}
                    onChange={() => onColumnToggle(option.key)}
                  />
                  <span>{option.label}</span>
                </label>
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
