import { useMemo, useState } from 'react';
import { Badge, Button } from '../../components/elements';
import {
  DataTableToolbar,
  FilterControlsPanel,
  FilterField,
  FilterSelect,
  SearchInput as ToolbarSearchInput,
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

const statusVariant = (status: WorkflowItem['status']): 'success' | 'primary' | 'neutral' => (
  status === 'Готово' ? 'success' : status === 'В работе' ? 'primary' : 'neutral'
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

const columns: ColumnDef<WorkflowItem>[] = [
  {
    key: 'name',
    label: 'Компонент',
    width: 'minmax(210px, 1.3fr)',
    sortable: true,
    visible: true,
    order: 0,
    render: (item) => (
      <span className={styles.primaryCell}>
        <strong>{item.name}</strong>
        <span>{item.owner}</span>
      </span>
    ),
  },
  {
    key: 'status',
    label: 'Статус',
    width: 'minmax(110px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: (item) => <Badge variant={statusVariant(item.status)}>{item.status}</Badge>,
  },
  {
    key: 'updated',
    label: 'Обновлено',
    width: 'minmax(120px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 2,
  },
];

const contractLines = [
  {
    task: 'Быстрый поиск',
    contract: 'DataTableToolbar + SearchInput',
    note: 'Компактный сценарий над одной таблицей',
  },
  {
    task: 'Несколько фильтров',
    contract: 'FilterControlsPanel + FilterField',
    note: 'Подписанные поля с устойчивой раскладкой',
  },
  {
    task: 'Данные',
    contract: 'DataTable + TablePagination',
    note: 'Сортировка, responsive cards и пагинация в общем контракте',
  },
];

export const DataWorkflowComparison = () => {
  const [compactQuery, setCompactQuery] = useState('');
  const [compactSort, setCompactSort] = useState({ field: 'name', desc: false });
  const [advancedQuery, setAdvancedQuery] = useState('');
  const [advancedStatus, setAdvancedStatus] = useState<WorkflowStatus>('Все статусы');
  const [advancedSort, setAdvancedSort] = useState({ field: 'name', desc: false });

  const compactItems = useMemo(
    () => filterWorkflowItems(workflowItems, compactQuery, 'Все статусы'),
    [compactQuery],
  );
  const advancedItems = useMemo(
    () => filterWorkflowItems(workflowItems, advancedQuery, advancedStatus),
    [advancedQuery, advancedStatus],
  );

  const resetAdvanced = () => {
    setAdvancedQuery('');
    setAdvancedStatus('Все статусы');
  };

  const toggleSort = (
    setSort: React.Dispatch<React.SetStateAction<{ field: string; desc: boolean }>>,
    field: string,
  ) => setSort((current) => ({
    field,
    desc: current.field === field ? !current.desc : false,
  }));

  return (
    <section className={styles.workflow} id="comparison-data" aria-labelledby="comparison-data-title">
      <div className={styles.workflowHeading}>
        <div>
          <h3 id="comparison-data-title">Таблицы и фильтры: два поддерживаемых сценария</h3>
          <p>
            Компактный toolbar подходит для одного запроса, а расширенная панель — для нескольких условий.
            Оба сценария используют одну таблицу и одни глобальные токены.
          </p>
        </div>
        <Badge variant="info">Живой workflow</Badge>
      </div>

      <div className={styles.mappingLane} aria-label="Контракты таблиц и фильтров">
        {contractLines.map((line) => (
          <div className={styles.mappingLine} key={line.task}>
            <strong>{line.task}</strong>
            <span aria-hidden="true">→</span>
            <code>{line.contract}</code>
            <small>{line.note}</small>
          </div>
        ))}
      </div>

      <div className={styles.workflowPanels}>
        <section className={styles.workflowPanel} data-contract="compact" aria-labelledby="compact-data-title">
          <header className={styles.panelHeading}>
            <div>
              <span>Компактный сценарий</span>
              <h4 id="compact-data-title">Toolbar + DataTable</h4>
            </div>
            <code>components/table-toolbar · components/table</code>
          </header>

          <DataTableToolbar
            left={<Badge variant={compactQuery ? 'info' : 'neutral'}>{compactItems.length} записи</Badge>}
            right={(
              <ToolbarSearchInput
                aria-label="Компактный сценарий: поиск в таблице"
                placeholder="Поиск"
                value={compactQuery}
                onChange={setCompactQuery}
              />
            )}
          />
          <div className={styles.tableViewport}>
            <DataTable
              ariaLabel="Компактная таблица каталога"
              data={compactItems}
              columns={columns}
              getItemId={(item) => item.id}
              getRowLabel={(item) => item.name}
              compact
              responsiveCards
              sortState={compactSort}
              onSort={(field) => toggleSort(setCompactSort, field)}
              pagination={{ initialPageSize: 2, pageSizeOptions: [2, 3] }}
              emptyMessage="Нет совпадений. Измените строку поиска."
            />
          </div>
        </section>

        <section className={styles.workflowPanel} data-contract="advanced" aria-labelledby="advanced-data-title">
          <header className={styles.panelHeading}>
            <div>
              <span>Расширенный сценарий</span>
              <h4 id="advanced-data-title">FilterControlsPanel + DataTable</h4>
            </div>
            <code>components/table-toolbar · components/table</code>
          </header>

          <DataTableToolbar
            left={(
              <Badge variant={advancedQuery || advancedStatus !== 'Все статусы' ? 'info' : 'neutral'}>
                {advancedQuery || advancedStatus !== 'Все статусы' ? 'Фильтр активен' : 'Без фильтров'}
              </Badge>
            )}
            right={<Button size="small" variant="ghost" onClick={resetAdvanced}>Сбросить</Button>}
          />
          <FilterControlsPanel>
            <FilterField label="Статус">
              <FilterSelect
                aria-label="Расширенный сценарий: статус"
                value={advancedStatus}
                onChange={(event) => setAdvancedStatus(event.target.value as WorkflowStatus)}
              >
                <option>Все статусы</option>
                <option>Готово</option>
                <option>В работе</option>
                <option>Черновик</option>
              </FilterSelect>
            </FilterField>
            <FilterField label="Быстрый поиск">
              <ToolbarSearchInput
                aria-label="Расширенный сценарий: поиск в таблице"
                placeholder="Имя или владелец"
                value={advancedQuery}
                onChange={setAdvancedQuery}
                size="default"
              />
            </FilterField>
          </FilterControlsPanel>

          <div className={styles.tableViewport}>
            <DataTable
              ariaLabel="Расширенная таблица каталога"
              data={advancedItems}
              columns={columns}
              getItemId={(item) => item.id}
              getRowLabel={(item) => item.name}
              compact
              responsiveCards
              sortState={advancedSort}
              onSort={(field) => toggleSort(setAdvancedSort, field)}
              pagination={{ initialPageSize: 2, pageSizeOptions: [2, 3] }}
              emptyMessage="Нет совпадений. Измените или сбросьте фильтры."
            />
          </div>
        </section>
      </div>

      <p className={styles.workflowNote}>
        <strong>Контракт:</strong> специальные ячейки, column settings и inline-редактирование остаются частью
        общего table stack и не требуют параллельной библиотеки компонентов.
      </p>
    </section>
  );
};
