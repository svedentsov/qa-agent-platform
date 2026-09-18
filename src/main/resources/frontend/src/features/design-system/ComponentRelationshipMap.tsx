import { Badge, type BadgeVariant } from '../../components/elements';
import styles from './ComponentRelationshipMap.module.css';

type ContractStatus = 'ready' | 'compose' | 'domain' | 'retire';

type ContractItem = {
  component: string;
  contract: string;
  status: ContractStatus;
  note: string;
};

type ContractGroup = {
  title: string;
  source: string;
  items: ContractItem[];
};

const statusMeta: Record<ContractStatus, { label: string; variant: BadgeVariant }> = {
  ready: { label: 'Готово', variant: 'success' },
  compose: { label: 'Композиция', variant: 'info' },
  domain: { label: 'Доменный', variant: 'warning' },
  retire: { label: 'К удалению', variant: 'danger' },
};

const contractGroups: ContractGroup[] = [
  {
    title: 'Поля, статусы и выбор',
    source: 'components/elements · FormFields · controls · SearchInput',
    items: [
      {
        component: 'Button, Input, Select, Textarea, Checkbox',
        contract: 'elements/*',
        status: 'ready',
        note: 'Нативная семантика, состояния disabled/error и единый focus-visible контур.',
      },
      {
        component: 'Field, FormFieldsGrid',
        contract: 'FormFields',
        status: 'ready',
        note: 'Связывает label, hint, error, required и aria-атрибуты с контролом.',
      },
      {
        component: 'SearchInput',
        contract: 'SearchInput',
        status: 'ready',
        note: 'Controlled-поиск, очистка по Escape и возврат фокуса после очистки.',
      },
      {
        component: 'RadioGroup, Switch, Slider',
        contract: 'controls/*',
        status: 'ready',
        note: 'Общие choice/range-контролы с клавиатурным управлением.',
      },
      {
        component: 'Badge',
        contract: 'elements/Badge',
        status: 'ready',
        note: 'Семантические варианты статуса; цвет никогда не является единственным сигналом.',
      },
    ],
  },
  {
    title: 'Заголовки, layout и навигация',
    source: 'components/containers · Tabs · toggle-group · *sidebar*',
    items: [
      {
        component: 'PageHeader, SectionHeader, AppHeader',
        contract: 'containers/*',
        status: 'ready',
        note: 'Общие заголовки страницы, секции и оболочки со слотами действий.',
      },
      {
        component: 'CollapsibleSection, Content, DetailPanel',
        contract: 'containers/*',
        status: 'ready',
        note: 'Устойчивые layout-контракты для раскрытия, карточек и боковой детализации.',
      },
      {
        component: 'Tabs, ToggleGroupNav, SectionNavigation, NavigationTabs',
        contract: 'Tabs · toggle-group',
        status: 'ready',
        note: 'Секционная строка композирует ToggleGroupNav, мобильный слот и действия; roving tabindex, стрелки, Home/End, скользящий индикатор и overflow-навигация остаются общими.',
      },
      {
        component: 'SidebarLayoutShell, SidebarToggleButton',
        contract: 'containers/SidebarLayoutShell',
        status: 'ready',
        note: 'Оболочка страницы с сохраняемым состоянием боковой панели.',
      },
      {
        component: 'FilterSidebar, ProjectSidebar, NavigationList, TableOfContents',
        contract: 'специализированные global organisms',
        status: 'compose',
        note: 'Выбор организма зависит от иерархии, поиска, reorder и URL-модели экрана.',
      },
    ],
  },
  {
    title: 'Таблицы и фильтрация',
    source: 'components/table · components/table-toolbar',
    items: [
      {
        component: 'DataTable',
        contract: 'table/DataTable',
        status: 'ready',
        note: 'Сортировка, selection, pagination, группировка и responsive cards.',
      },
      {
        component: 'TableHeader, TableRow, TableCheckbox, TableSortIcon',
        contract: 'внутренние части DataTable',
        status: 'compose',
        note: 'Не используются как параллельная таблица: поведение входит в общий DataTable.',
      },
      {
        component: 'DataTableToolbar, FilterControlsPanel, FilterField',
        contract: 'table-toolbar/*',
        status: 'ready',
        note: 'Компактная и расширенная фильтрация показаны выше как живой workflow.',
      },
      {
        component: 'FilterButton, FilterDropdown, ViewModeToggle, BulkActionButton',
        contract: 'table-toolbar composition',
        status: 'ready',
        note: 'Проверенные составные действия для рабочих таблиц.',
      },
      {
        component: 'TableColumnSettings, InlineEditableSelect, специальные cells',
        contract: 'table extensions',
        status: 'compose',
        note: 'Подключаются по необходимости через column и render contracts.',
      },
    ],
  },
  {
    title: 'Оверлеи, меню и обратная связь',
    source: 'components/{Modal,details-drawer,menu,Popover,Tooltip,feedback,toast}',
    items: [
      {
        component: 'Modal, ModalOverlay, DetailsDrawer',
        contract: 'глобальные dialog surfaces',
        status: 'ready',
        note: 'Portal, focus trap, возврат фокуса, Escape и CSP-safe геометрия.',
      },
      {
        component: 'Popover, Tooltip',
        contract: 'глобальные floating surfaces',
        status: 'ready',
        note: 'Viewport clamp, доступное описание и управление с клавиатуры.',
      },
      {
        component: 'DropdownMenu, ContextMenu, RowActionsMenu, Menu*',
        contract: 'menu/*',
        status: 'ready',
        note: 'Roving focus, пропуск disabled-пунктов и возврат фокуса на trigger.',
      },
      {
        component: 'FeedbackBanner, PageState',
        contract: 'feedback/*',
        status: 'ready',
        note: 'Статусы, loading/empty/error/denied и действия восстановления.',
      },
      {
        component: 'CspHotToaster + platformToast',
        contract: 'toast/*',
        status: 'ready',
        note: 'Provider-free уведомления с семантическими intent и доступным action.',
      },
      {
        component: 'ConfirmationDialogHost, confirmAction / alertAction / promptAction',
        contract: 'confirmation/*',
        status: 'ready',
        note: 'Императивный контракт сохранён для глобальных подтверждений и запросов.',
      },
    ],
  },
  {
    title: 'Оболочка и доменные утилиты',
    source: 'components/{RootSidebar,UserMenu,scroll,shared}',
    items: [
      {
        component: 'ThemeApplier',
        contract: 'глобальная тема и CSS custom properties',
        status: 'ready',
        note: 'Единственный источник светлой и тёмной темы приложения.',
      },
      {
        component: 'RootSidebar, UserMenu, SystemMetricsWidget',
        contract: 'app shell organisms',
        status: 'domain',
        note: 'Специализированные части оболочки, собранные из глобальных элементов.',
      },
      {
        component: 'ScrollOverlay, ScrollBar, ScrollThumb, ScrollContainer',
        contract: 'scroll/* + native overflow',
        status: 'compose',
        note: 'Используются только когда нативного scroll-контракта недостаточно.',
      },
      {
        component: 'MarkdownSurface, MermaidDiagram, TextHighlighter, StepCard, PlatformMark',
        contract: 'контентные и брендовые patterns',
        status: 'domain',
        note: 'Это доменные поверхности поверх глобальной темы, а не базовые контролы.',
      },
    ],
  },
];

export const ComponentRelationshipMap = () => (
  <section className={styles.map} id="comparison-map" aria-labelledby="comparison-map-title">
    <div className={styles.mapHeading}>
      <div>
        <h3 id="comparison-map-title">Карта контрактов всех глобальных компонентов</h3>
        <p>
          Карта фиксирует канонический источник, уровень готовности и случаи, где компонент собирается
          композицией или остаётся доменным паттерном.
        </p>
      </div>
      <div className={styles.legend} aria-label="Статусы контрактов">
        {(Object.keys(statusMeta) as ContractStatus[]).map((status) => (
          <Badge key={status} variant={statusMeta[status].variant}>{statusMeta[status].label}</Badge>
        ))}
      </div>
    </div>

    <div className={styles.groups}>
      {contractGroups.map((group) => (
        <section className={styles.group} key={group.title}>
          <header className={styles.groupHeading}>
            <h4>{group.title}</h4>
            <code>{group.source}</code>
          </header>
          <div className={styles.columnLabels} aria-hidden="true">
            <span>Компонент</span>
            <span>Канонический контракт</span>
            <span>Статус и решение</span>
          </div>
          <dl className={styles.rows}>
            {group.items.map((item) => {
              const meta = statusMeta[item.status];
              return (
                <div className={styles.row} key={item.component}>
                  <dt data-label="Компонент"><code>{item.component}</code></dt>
                  <dd data-label="Канонический контракт"><code>{item.contract}</code></dd>
                  <dd className={styles.resolution} data-label="Статус и решение">
                    <Badge variant={meta.variant}>{meta.label}</Badge>
                    <span>{item.note}</span>
                  </dd>
                </div>
              );
            })}
          </dl>
        </section>
      ))}
    </div>
  </section>
);
