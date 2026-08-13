import { useMemo, useState } from 'react';
import {
  Button,
  SearchBox,
  Select,
  Text,
} from '@fluentui/react-components';
import { ArrowClockwise20Regular, Search20Regular } from '@fluentui/react-icons';
import {
  AppDataGrid,
  AppFilterBar,
  AppFilterField,
  AppStatusBadge,
} from '../../components/fluent';
import type { AppDataGridColumn } from '../../components/fluent';
import { Badge as LegacyBadge, Button as LegacyButton } from '../../components/elements';
import {
  DataTableToolbar,
  FilterControlsPanel,
  FilterField as LegacyFilterField,
  FilterInput,
  FilterSelect,
  SearchInput as LegacyToolbarSearchInput,
} from '../../components/table-toolbar';
import { DataTable, type ColumnDef } from '../../components/table';
import styles from './DataWorkflowComparison.module.css';

type WorkflowItem = {
  id: string;
  name: string;
  owner: string;
  status: 'Готово' | 'В работе' | 'Черновик';
  updated: string;
};

type WorkflowStatus = WorkflowItem['status'] | 'Все статусы';

const workflowItems: WorkflowItem[] = [
  {
    id: 'component-catalog',
    name: 'Каталог компонентов',
    owner: 'Платформа',
    status: 'В работе',
    updated: '13.08.2026',
  },
  {
    id: 'semantic-tokens',
    name: 'Семантические токены',
    owner: 'Design Ops',
    status: 'Готово',
    updated: '12.08.2026',
  },
  {
    id: 'migration-plan',
    name: 'План миграции',
    owner: 'Frontend',
    status: 'Черновик',
    updated: '11.08.2026',
  },
];

const workflowStatusTone = (status: WorkflowItem['status']): 'success' | 'informative' | 'neutral' => (
  status === 'Готово' ? 'success' : status === 'В работе' ? 'informative' : 'neutral'
);

const normalize = (value: string) => value.toLocaleLowerCase('ru-RU');

const filterWorkflowItems = (items: WorkflowItem[], query: string, status: WorkflowStatus) => {
  const normalizedQuery = normalize(query.trim());

  return items.filter((item) => {
    const searchable = normalize(`${item.name} ${item.owner} ${item.status} ${item.updated}`);
    return (!normalizedQuery || searchable.includes(normalizedQuery))
      && (status === 'Все статусы' || item.status === status);
  });
};

const legacyColumns: ColumnDef<WorkflowItem>[] = [
  {
    key: 'name',
    label: 'Компонент',
    width: 'minmax(210px, 1.3fr)',
    sortable: true,
    visible: true,
    order: 0,
    render: (item) => <strong>{item.name}</strong>,
  },
  {
    key: 'owner',
    label: 'Владелец',
    width: 'minmax(120px, 0.8fr)',
    sortable: true,
    visible: true,
    order: 1,
  },
  {
    key: 'status',
    label: 'Статус',
    width: 'minmax(110px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 2,
    render: (item) => (
      <LegacyBadge variant={item.status === 'Готово' ? 'success' : item.status === 'В работе' ? 'primary' : 'neutral'}>
        {item.status}
      </LegacyBadge>
    ),
  },
];

const mappingLines = [
  {
    fluent: 'AppFilterBar + AppFilterField',
    legacy: 'DataTableToolbar + FilterControlsPanel + FilterField',
    note: 'Панель фильтров и её семантика',
  },
  {
    fluent: 'AppDataGrid',
    legacy: 'DataTable + TableHeader + TableRow',
    note: 'Сортировка, строки и адаптация',
  },
  {
    fluent: 'pageSize / selectionMode / renderCell',
    legacy: 'TablePagination / TableCheckbox / специальные cells',
    note: 'Часть поведения встроена, часть остаётся композицией',
  },
];

export const DataWorkflowComparison = () => {
  const [fluentQuery, setFluentQuery] = useState('');
  const [fluentStatus, setFluentStatus] = useState<WorkflowStatus>('Все статусы');
  const [legacyQuery, setLegacyQuery] = useState('');
  const [legacyStatus, setLegacyStatus] = useState<WorkflowStatus>('Все статусы');
  const [legacySort, setLegacySort] = useState({ field: 'name', desc: false });

  const fluentItems = useMemo(
    () => filterWorkflowItems(workflowItems, fluentQuery, fluentStatus),
    [fluentQuery, fluentStatus],
  );
  const legacyItems = useMemo(
    () => filterWorkflowItems(workflowItems, legacyQuery, legacyStatus),
    [legacyQuery, legacyStatus],
  );
  const fluentColumns = useMemo<AppDataGridColumn<WorkflowItem>[]>(() => [
    {
      columnId: 'name',
      label: 'Компонент',
      minWidth: 260,
      idealWidth: 350,
      compare: (left, right) => left.name.localeCompare(right.name, 'ru'),
      renderCell: (item) => (
        <span className={styles.primaryCell}>
          <Text weight="semibold">{item.name}</Text>
          <Text size={200}>{item.owner}</Text>
        </span>
      ),
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 145,
      idealWidth: 170,
      compare: (left, right) => left.status.localeCompare(right.status, 'ru'),
      renderCell: (item) => <AppStatusBadge tone={workflowStatusTone(item.status)}>{item.status}</AppStatusBadge>,
    },
    {
      columnId: 'updated',
      label: 'Обновлено',
      minWidth: 150,
      idealWidth: 170,
      compare: (left, right) => left.updated.localeCompare(right.updated, 'ru'),
      renderCell: (item) => item.updated,
    },
  ], []);

  const resetFluent = () => {
    setFluentQuery('');
    setFluentStatus('Все статусы');
  };
  const resetLegacy = () => {
    setLegacyQuery('');
    setLegacyStatus('Все статусы');
  };

  return (
    <section className={styles.workflow} id="comparison-data" aria-labelledby="comparison-data-title">
      <div className={styles.workflowHeading}>
        <div>
          <h3 id="comparison-data-title">Фильтры и таблицы: один сценарий, два контракта</h3>
          <p>
            На широком экране реальные таблицы стоят рядом: каждая сохраняет свой минимальный размер и внутреннюю
            прокрутку. Ниже 1200 px они складываются в один столбец, не создавая прокрутку всей страницы.
          </p>
        </div>
        <AppStatusBadge tone="informative">Сравнение workflow</AppStatusBadge>
      </div>

      <div className={styles.mappingLane} aria-label="Соответствия таблиц и фильтров">
        {mappingLines.map((line) => (
          <div className={styles.mappingLine} key={line.fluent}>
            <code>{line.fluent}</code>
            <span aria-hidden="true">↔</span>
            <code>{line.legacy}</code>
            <small>{line.note}</small>
          </div>
        ))}
      </div>

      <div className={styles.workflowPanels}>
        <section className={styles.workflowPanel} data-layer="fluent" aria-labelledby="fluent-data-title">
          <header className={styles.panelHeading}>
            <div>
              <span>Fluent / рекомендуется</span>
              <h4 id="fluent-data-title">AppFilterBar + AppDataGrid</h4>
            </div>
            <code>components/fluent</code>
          </header>

          <AppFilterBar
            label="Fluent: фильтры таблицы сравнения"
            resultCount={fluentItems.length}
            resultLabel="записи"
            appliedFilters={fluentQuery || fluentStatus !== 'Все статусы'
              ? <AppStatusBadge tone="informative">Фильтр активен</AppStatusBadge>
              : undefined}
            actions={(
              <Button appearance="subtle" icon={<ArrowClockwise20Regular />} onClick={resetFluent}>
                Сбросить
              </Button>
            )}
          >
            <AppFilterField label="Поиск" description="Имя компонента, владелец, статус или дата.">
              <SearchBox
                aria-label="Fluent: поиск в таблице сравнения"
                contentBefore={<Search20Regular />}
                placeholder="Найти компонент"
                value={fluentQuery}
                onChange={(_, data) => setFluentQuery(data.value)}
              />
            </AppFilterField>
            <AppFilterField label="Статус">
              <Select
                aria-label="Fluent: статус таблицы сравнения"
                value={fluentStatus}
                onChange={(event) => setFluentStatus(event.target.value as WorkflowStatus)}
              >
                <option>Все статусы</option>
                <option>Готово</option>
                <option>В работе</option>
                <option>Черновик</option>
              </Select>
            </AppFilterField>
          </AppFilterBar>

          <div className={styles.tableViewport}>
            <AppDataGrid
              ariaLabel="Fluent: таблица сравнения"
              columns={fluentColumns}
              items={fluentItems}
              getRowId={(item) => item.id}
              getRowLabel={(item) => item.name}
              responsiveCards
              fillAvailableWidth
              pageSize={2}
              pageResetKey={`${fluentQuery}-${fluentStatus}`}
              emptyTitle="Нет совпадений"
              emptyDescription="Измените параметры Fluent-фильтра или сбросьте их."
              emptyAction={<Button appearance="secondary" onClick={resetFluent}>Сбросить фильтры</Button>}
            />
          </div>
        </section>

        <section className={styles.workflowPanel} data-layer="legacy" aria-labelledby="legacy-data-title">
          <header className={styles.panelHeading}>
            <div>
              <span>Legacy / поддерживается</span>
              <h4 id="legacy-data-title">DataTableToolbar + DataTable</h4>
            </div>
            <code>components/table-toolbar · components/table</code>
          </header>

          <DataTableToolbar
            left={<LegacyButton size="small" variant="ghost" onClick={resetLegacy}>Сбросить</LegacyButton>}
            right={(
              <LegacyToolbarSearchInput
                aria-label="Legacy: поиск в таблице сравнения"
                placeholder="Поиск"
                value={legacyQuery}
                onChange={(event) => setLegacyQuery(event.target.value)}
              />
            )}
          />
          <FilterControlsPanel>
            <LegacyFilterField label="Статус">
              <FilterSelect
                aria-label="Legacy: статус таблицы сравнения"
                value={legacyStatus}
                onChange={(event) => setLegacyStatus(event.target.value as WorkflowStatus)}
              >
                <option>Все статусы</option>
                <option>Готово</option>
                <option>В работе</option>
                <option>Черновик</option>
              </FilterSelect>
            </LegacyFilterField>
            <LegacyFilterField label="Быстрый поиск">
              <FilterInput
                aria-label="Legacy: быстрый поиск в таблице сравнения"
                placeholder="Имя или владелец"
                value={legacyQuery}
                onChange={(event) => setLegacyQuery(event.target.value)}
              />
            </LegacyFilterField>
          </FilterControlsPanel>

          <div className={styles.tableViewport}>
            <DataTable
              ariaLabel="Legacy: таблица сравнения"
              data={legacyItems}
              columns={legacyColumns}
              getItemId={(item) => item.id}
              pagination={false}
              compact
              sortState={legacySort}
              onSort={(field) => setLegacySort((current) => ({
                field,
                desc: current.field === field ? !current.desc : false,
              }))}
              emptyMessage="Нет совпадений. Измените или сбросьте legacy-фильтры."
            />
          </div>
        </section>
      </div>

      <p className={styles.workflowNote}>
        <strong>Важно:</strong> <code>TableColumnSettings</code>, <code>InlineEditableSelect</code> и drag-selection
        не имеют App-адаптера. В новом слое их собирают из Fluent-примитивов или оставляют в legacy до отдельной миграции.
      </p>
    </section>
  );
};
