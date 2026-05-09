import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { FlaskConical, Layers } from 'lucide-react';
import { AgentCategory, AgentDefinition, AgentLevel } from '../../types';
import { useAgentsPageStore, useFilteredAgents } from './useAgentsPageStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useRouter } from '../../hooks/useRouter';
import { AgentLevelIndicator } from './components/AgentLevelIndicator';
import { CategoryCell } from './components/CategoryCell';
import { DescriptionCell } from './components/DescriptionCell';
import { TagsCountCell } from './components/TagsCountCell';
import { AgentDetailsDrawer, DrawerTab } from './components/AgentDetailsDrawer';
import { DRAFT_TESTBENCH_PATH, hasDraftTestbench } from './testbench/navigation';
import { FilterSidebar, Heading, SearchInput, SectionHeader, ToggleGroup, ToggleOption } from '../../components';
import {
  CHECKBOX_COLUMN_WIDTH,
  ColumnDef,
  DataTable,
  SortState,
  useTableSelection,
  useTableSettings,
} from '../../components/table';
import { formatDate } from '../../utils/formatters';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './AgentsPage.module.css';
import tableStyles from '../../components/table/styles/Table.module.css';

const LEVEL_OPTIONS: ToggleOption[] = [
  { id: 'ALL', label: 'Все уровни' },
  { id: 'L2', label: 'L2' },
  { id: 'L3', label: 'L3' },
  { id: 'L4', label: 'L4' },
  { id: 'L5', label: 'L5' },
  { id: 'L6', label: 'L6' },
];

const COLUMNS: ColumnDef<AgentDefinition>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'name', label: 'Название', width: 'minmax(220px, 280px)', sortable: true, visible: true, order: 1 },
  { key: 'description', label: 'Описание', width: 'minmax(300px, 2fr)', sortable: true, visible: true, order: 2 },
  { key: 'category', label: 'Категория', width: '140px', sortable: true, visible: true, order: 3 },
  { key: 'tags', label: 'Теги', width: '70px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'lastRunAt', label: 'Последний запуск', width: '140px', sortable: true, visible: false, order: 5 },
  { key: 'updatedAt', label: 'Изменен', width: '140px', sortable: true, visible: false, order: 6 },
  { key: 'createdAt', label: 'Создан', width: '140px', sortable: true, visible: false, order: 7 },
  { key: 'level', label: 'Слой', width: '90px', sortable: true, visible: true, order: 8 },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 9 },
];

export const AgentsPage: FC = () => {
  const fetchAgents = useAgentsPageStore((state) => state.fetchAgents);
  const selectedAgent = useAgentsPageStore((state) => state.selectedAgent);
  const selectAgent = useAgentsPageStore((state) => state.selectAgent);

  const searchTerm = useAgentsPageStore((state) => state.searchTerm);
  const levelFilter = useAgentsPageStore((state) => state.levelFilter);
  const categoryFilter = useAgentsPageStore((state) => state.categoryFilter);
  const allAgents = useAgentsPageStore((state) => state.allAgents);
  const categories = useAgentsPageStore((state) => state.categories);

  const setSearchTerm = useAgentsPageStore((state) => state.setSearchTerm);
  const setLevelFilter = useAgentsPageStore((state) => state.setLevelFilter);
  const setCategoryFilter = useAgentsPageStore((state) => state.setCategoryFilter);
  const fetchCategories = useAgentsPageStore((state) => state.fetchCategories);

  const { filteredAgents, isLoading, error, isAnyFilterActive } = useFilteredAgents();
  const [sortState, setSortState] = useState<SortState>({ field: 'name', desc: false });
  const [activeDrawerTab, setActiveDrawerTab] = useState<DrawerTab>('prompt');
  const [drawerWidth, setDrawerWidth] = useState(440);
  const setTitle = usePageTitleStore((state) => state.setTitle);
  const contentLayout = useThemeStore((state) => state.contentLayout);
  const { navigate } = useRouter();

  useEffect(() => {
    fetchAgents();
    fetchCategories();
    return () => {
      setTitle(null);
    };
  }, [fetchAgents, fetchCategories, setTitle]);

  useEffect(() => {
    if (selectedAgent) {
      setTitle(selectedAgent.name);
    } else {
      setTitle(null);
    }
  }, [selectedAgent, setTitle]);

  const categoriesMap = useMemo(() => new Map(categories.map((c) => [c.name, c])), [categories]);
  const sortedCategories = useMemo(
    () => [...categories].sort((a, b) => a.displayName.localeCompare(b.displayName, 'ru')),
    [categories]
  );
  const levelScopedAgents = useMemo(() => {
    if (levelFilter === 'ALL') {
      return allAgents;
    }
    return allAgents.filter((agent) => agent.level === levelFilter);
  }, [allAgents, levelFilter]);
  const categoryCounts = useMemo(() => {
    const counts = new Map<string, number>();
    for (const agent of levelScopedAgents) {
      if (!agent.category) continue;
      counts.set(agent.category, (counts.get(agent.category) ?? 0) + 1);
    }
    return counts;
  }, [levelScopedAgents]);
  const sidebarItems = useMemo(
    () => [
      {
        id: 'ALL',
        label: 'Все категории',
        icon: <Layers size={16} />,
        count: levelScopedAgents.length,
      },
      ...sortedCategories.map((cat) => ({
        id: cat.name,
        label: cat.displayName,
        count: categoryCounts.get(cat.name) ?? 0,
      })),
    ],
    [categoryCounts, levelScopedAgents.length, sortedCategories]
  );

  const {
    columns: configuredColumns,
    isLoaded: isColumnsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<AgentDefinition>('agents-table', COLUMNS);

  const columns = useMemo((): ColumnDef<AgentDefinition>[] => {
    return configuredColumns.map((col) => ({
      ...col,
      render: (agent: AgentDefinition) => {
        switch (col.key) {
          case 'checkbox':
          case 'actions':
            return null;
          case 'name':
            return (
              <div className={styles.mainInfo}>
                <div className={styles.nameWrapper}>
                  <button type="button" className={styles.agentNameBtn} onClick={() => selectAgent(agent)}>
                    {agent.name}
                  </button>
                </div>
              </div>
            );
          case 'description':
            return <DescriptionCell text={agent.description} />;
          case 'category':
            return (
              <CategoryCell
                category={agent.category}
                categoryInfo={agent.category ? categoriesMap.get(agent.category) : undefined}
                onClick={agent.category ? () => setCategoryFilter(agent.category) : undefined}
                size="lg"
              />
            );
          case 'tags':
            return <TagsCountCell tags={agent.tags ?? []} />;
          case 'lastRunAt':
            return <span className={tableStyles.tableTextMuted}>{agent.lastRunAt ? formatDate(agent.lastRunAt) : '-'}</span>;
          case 'updatedAt':
            return <span className={tableStyles.tableTextMuted}>{agent.updatedAt ? formatDate(agent.updatedAt) : '-'}</span>;
          case 'createdAt':
            return <span className={tableStyles.tableTextMuted}>{agent.createdAt ? formatDate(agent.createdAt) : '-'}</span>;
          case 'level':
            return <AgentLevelIndicator level={agent.level} />;
          default:
            return null;
        }
      },
    }));
  }, [configuredColumns, categoriesMap, selectAgent, setCategoryFilter]);

  const sortedAgents = useMemo(() => {
    const sorted = [...filteredAgents];
    sorted.sort((a, b) => {
      const field = sortState.field as keyof AgentDefinition;
      const av = a[field];
      const bv = b[field];

      if (field === 'lastRunAt' || field === 'updatedAt' || field === 'createdAt') {
        const ad = av ? new Date(av as string).getTime() : 0;
        const bd = bv ? new Date(bv as string).getTime() : 0;
        return sortState.desc ? bd - ad : ad - bd;
      }

      if (field === 'tags') {
        const ac = (a.tags ?? []).length;
        const bc = (b.tags ?? []).length;
        return sortState.desc ? bc - ac : ac - bc;
      }

      if (typeof av === 'string' && typeof bv === 'string') {
        const cmp = av.localeCompare(bv, 'ru');
        return sortState.desc ? -cmp : cmp;
      }

      return 0;
    });
    return sorted;
  }, [filteredAgents, sortState]);

  const agentIds = useMemo(() => sortedAgents.map((agent) => agent.name), [sortedAgents]);
  const { selectedIds, isAllSelected, isIndeterminate, selectAll, selectRow, setSelectedIds } = useTableSelection(agentIds);
  const detailingIds = useMemo(
    () => (selectedAgent ? new Set([selectedAgent.name]) : new Set<string>()),
    [selectedAgent]
  );

  const handleSort = useCallback((field: string) => {
    setSortState((prev) => ({
      field,
      desc: prev.field === field ? !prev.desc : false,
    }));
  }, []);

  const columnSettings = useMemo(
    () => ({
      allColumns: configuredColumns,
      onToggleVisibility: toggleColumnVisibility,
      onMoveColumn: moveColumn,
      onReset: resetSettings,
    }),
    [configuredColumns, toggleColumnVisibility, moveColumn, resetSettings]
  );

  const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') {
        return;
      }

      const target = event.target as HTMLElement | null;
      if (
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable)
      ) {
        return;
      }

      if (sortedAgents.length === 0) {
        return;
      }

      event.preventDefault();

      const currentIndex = selectedAgent
        ? sortedAgents.findIndex((agent) => agent.name === selectedAgent.name)
        : -1;

      if (event.key === 'ArrowDown') {
        const nextIndex = currentIndex < sortedAgents.length - 1 ? currentIndex + 1 : 0;
        if (document.activeElement instanceof HTMLElement) {
          document.activeElement.blur();
        }
        selectAgent(sortedAgents[nextIndex]);
        return;
      }

      const previousIndex = currentIndex > 0 ? currentIndex - 1 : sortedAgents.length - 1;
      if (document.activeElement instanceof HTMLElement) {
        document.activeElement.blur();
      }
      selectAgent(sortedAgents[previousIndex]);
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [selectAgent, selectedAgent, sortedAgents]);

  useEffect(() => {
    const handleEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || !selectedAgent) {
        return;
      }
      event.preventDefault();
      selectAgent(null);
    };

    window.addEventListener('keydown', handleEscape);
    return () => window.removeEventListener('keydown', handleEscape);
  }, [selectedAgent, selectAgent]);

  return (
    <div className={containerClass}>
      <div className={sharedStyles.layout}>
        <FilterSidebar
          title="Категории"
          items={sidebarItems}
          activeId={categoryFilter}
          onSelect={(id) => setCategoryFilter(id as AgentCategory | 'ALL')}
        />

        <div className={sharedStyles.content}>
          <SectionHeader
            isPageHeader
            title={<Heading level={2}>Каталог агентов</Heading>}
            actions={
              <>
                <SearchInput value={searchTerm} onChange={setSearchTerm} placeholder="Найти агента..." />
                <ToggleGroup
                  options={LEVEL_OPTIONS}
                  activeOption={levelFilter}
                  onChange={(id) => setLevelFilter(id as AgentLevel | 'ALL')}
                />
              </>
            }
          />

          <div className={`${sharedStyles.contentInner} ${styles.contentBody}`}>
            <div className={styles.tableSection}>
              {error ? (
                <div className={styles.centered}>
                  <div className={styles.errorAlert}>Не удалось загрузить список агентов: {error.message}</div>
                </div>
              ) : (
                <DataTable<AgentDefinition>
                  className={styles.tableWrapper}
                  data={sortedAgents}
                  columns={columns}
                  getItemId={(agent) => agent.name}
                  detailingIds={detailingIds}
                  selectedIds={selectedIds}
                  onSelectRow={selectRow}
                  onSelectAll={selectAll}
                  onSelectIds={setSelectedIds}
                  isAllSelected={isAllSelected}
                  isIndeterminate={isIndeterminate}
                  isLoading={isLoading || !isColumnsLoaded}
                  sortState={sortState}
                  onSort={handleSort}
                  renderActions={(agent) =>
                    hasDraftTestbench(agent.name) ? (
                      <button
                        type="button"
                        className={tableStyles.iconBtn}
                        title="Открыть стенд"
                        aria-label="Открыть стенд генерации черновиков"
                        onClick={(event) => {
                          event.stopPropagation();
                          navigate(DRAFT_TESTBENCH_PATH);
                        }}
                      >
                        <FlaskConical size={16} />
                      </button>
                    ) : null
                  }
                  columnSettings={columnSettings}
                  onRowClick={(agent) => {
                    selectAgent(agent);
                    setActiveDrawerTab((prev) => (selectedAgent?.name === agent.name ? prev : 'prompt'));
                  }}
                  emptyMessage={
                    isAnyFilterActive
                      ? 'Агенты не найдены по заданным фильтрам.'
                      : 'Нет зарегистрированных агентов.'
                  }
                />
              )}
            </div>

            <AgentDetailsDrawer
              agent={selectedAgent}
              isOpen={Boolean(selectedAgent)}
              activeTab={activeDrawerTab}
              width={drawerWidth}
              categoryLabel={selectedAgent?.category ? categoriesMap.get(selectedAgent.category)?.displayName : undefined}
              onClose={() => {
                selectAgent(null);
                setActiveDrawerTab('prompt');
              }}
              onTabChange={setActiveDrawerTab}
              onResize={setDrawerWidth}
            />
          </div>
        </div>
      </div>
    </div>
  );
};
