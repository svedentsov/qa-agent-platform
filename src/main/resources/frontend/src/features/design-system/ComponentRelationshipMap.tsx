import { AppStatusBadge, type AppStatusTone } from '../../components/fluent';
import styles from './ComponentRelationshipMap.module.css';

type MappingStatus = 'direct' | 'compose' | 'bridge' | 'legacy';

type MappingItem = {
  legacy: string;
  modern: string;
  status: MappingStatus;
  note: string;
};

type MappingGroup = {
  title: string;
  legacySource: string;
  items: MappingItem[];
};

const statusMeta: Record<MappingStatus, { label: string; tone: AppStatusTone }> = {
  direct: { label: 'Прямая замена', tone: 'success' },
  compose: { label: 'Собрать из Fluent', tone: 'informative' },
  bridge: { label: 'Общий мост', tone: 'warning' },
  legacy: { label: 'Оставить legacy', tone: 'neutral' },
};

const mappingGroups: MappingGroup[] = [
  {
    title: 'Поля, статусы и раскрытие',
    legacySource: 'components/elements · FormFields · SearchInput',
    items: [
      {
        legacy: 'Button, Input, Select, Textarea, Checkbox',
        modern: 'Fluent Button, Field + Input / Select / Textarea, Checkbox',
        status: 'direct',
        note: 'Для новых экранов используются Fluent-примитивы; Field берёт на себя label, hint и validation.',
      },
      {
        legacy: 'Badge',
        modern: 'AppStatusBadge / Fluent Badge',
        status: 'direct',
        note: 'AppStatusBadge — для семантических статусов; обычный Badge — для нейтральной метаинформации.',
      },
      {
        legacy: 'FormField, FormGroup',
        modern: 'Field',
        status: 'direct',
        note: 'Единый Fluent-контракт поля с доступной подписью и сообщениями состояния.',
      },
      {
        legacy: 'FormFieldsGrid, Heading',
        modern: 'локальная grid-раскладка + Text as="h*"',
        status: 'compose',
        note: 'Это layout и типографика, а не отдельный App-адаптер.',
      },
      {
        legacy: 'SearchInput',
        modern: 'SearchBox',
        status: 'direct',
        note: 'Контрол поиска с одинаковой controlled-моделью value / onChange.',
      },
      {
        legacy: 'CollapsibleSection',
        modern: 'Accordion + AccordionItem',
        status: 'direct',
        note: 'Для раскрываемого содержимого; ниже показан живой парный пример.',
      },
    ],
  },
  {
    title: 'Заголовки, layout и navigation',
    legacySource: 'components/containers · Tabs · toggle-group · *sidebar*',
    items: [
      {
        legacy: 'PageHeader',
        modern: 'AppPageHeader',
        status: 'direct',
        note: 'Заголовок уровня страницы с title, description и actions. Фактический пример — шапка этой страницы.',
      },
      {
        legacy: 'SectionHeader, Content',
        modern: 'Text + Card + локальная раскладка',
        status: 'compose',
        note: 'Готового AppSectionHeader или AppContent сегодня нет.',
      },
      {
        legacy: 'DetailPanel',
        modern: 'AppDetailsDrawer',
        status: 'direct',
        note: 'Управляемая drawer-панель с modal/non-modal режимом, размером и возвратом фокуса.',
      },
      {
        legacy: 'AppHeader',
        modern: 'используется внутри AppPageHeader',
        status: 'bridge',
        note: 'Общий слой пока участвует в новом адаптере, поэтому это мост, а не завершённая замена.',
      },
      {
        legacy: 'Tabs, NavigationTabs',
        modern: 'TabList + Tab + локальный header/actions',
        status: 'direct',
        note: 'TabList заменяет выбор раздела; оболочка NavigationTabs собирается композицией.',
      },
      {
        legacy: 'ToggleGroup, ToggleButton, ToggleHighlight',
        modern: 'Fluent ToggleButton или ToolbarRadioGroup',
        status: 'compose',
        note: 'ToggleHighlight — внутренняя legacy-анимация, отдельного аналога ей не требуется.',
      },
      {
        legacy: 'SidebarLayoutShell, SidebarToggleButton',
        modern: 'NavDrawer + Nav + NavItem',
        status: 'compose',
        note: 'Нового AppNavigationSidebar пока нет; shell требует отдельного продуктового решения.',
      },
      {
        legacy: 'FilterSidebar, ProjectSidebar, NavigationList, TableOfContents',
        modern: 'Nav / Tree + SearchBox + Badge + Button',
        status: 'compose',
        note: 'Есть библиотечные строительные блоки, но нет drop-in App-адаптера. Drag/reorder остаётся legacy-функцией.',
      },
      {
        legacy: 'NavigationListLoading, NavigationListEmpty',
        modern: 'Spinner / AppPageState',
        status: 'compose',
        note: 'Выбор зависит от масштаба: список, панель или вся страница.',
      },
    ],
  },
  {
    title: 'Таблицы и фильтрация',
    legacySource: 'components/table · components/table-toolbar',
    items: [
      {
        legacy: 'DataTable',
        modern: 'AppDataGrid',
        status: 'direct',
        note: 'Сортировка, selection, pagination и responsive cards собраны в одном App-адаптере.',
      },
      {
        legacy: 'TableHeader, TableRow, TableCheckbox, TableSortIcon, TablePagination',
        modern: 'columns, compare, selectionMode, pageSize в AppDataGrid',
        status: 'direct',
        note: 'Эти legacy-атомы не переносятся отдельно: их поведение входит в контракт grid.',
      },
      {
        legacy: 'DataTableToolbar, FilterControlsPanel, FilterField',
        modern: 'AppFilterBar + AppFilterField',
        status: 'direct',
        note: 'Фильтры и метаданные результата показаны ниже как один живой workflow.',
      },
      {
        legacy: 'FilterInput, FilterSelect, toolbar SearchInput',
        modern: 'Input, Select, SearchBox внутри AppFilterBar',
        status: 'direct',
        note: 'Контролы остаются примитивами, но получают единый контейнер и доступные labels.',
      },
      {
        legacy: 'FilterButton, FilterDropdown, ViewModeToggle, BulkActionButton',
        modern: 'Button + Popover/Menu, ToggleButton/Toolbar',
        status: 'compose',
        note: 'Это комбинации Fluent-примитивов; отдельные App-обёртки пока не заведены.',
      },
      {
        legacy: 'TableColumnSettings, InlineEditableSelect, TitleCell / DateCell / AuthorCell',
        modern: 'Popover + Checkbox, Select/Combobox, renderCell',
        status: 'compose',
        note: 'Кандидаты для следующих специализированных App-адаптеров.',
      },
      {
        legacy: 'MiniProgress',
        modern: 'ProgressBar',
        status: 'direct',
        note: 'Прямая библиотечная замена для значения прогресса.',
      },
      {
        legacy: 'SelectionRect, useDragSelection',
        modern: 'нет эквивалента в AppDataGrid',
        status: 'legacy',
        note: 'Оставить в legacy до отдельной реализации drag-selection.',
      },
    ],
  },
  {
    title: 'Оверлеи, меню и обратная связь',
    legacySource: 'components/{Modal,menu,Popover,Tooltip,confirmation,shared}',
    items: [
      {
        legacy: 'Modal, ModalOverlay',
        modern: 'AppDialog',
        status: 'direct',
        note: 'Декларативный Dialog с фокусом, действиями, шириной и modalType.',
      },
      {
        legacy: 'Popover, Tooltip',
        modern: 'Fluent Popover, Tooltip',
        status: 'direct',
        note: 'Стандартные Fluent-примитивы для плавающих пояснений и поверхностей.',
      },
      {
        legacy: 'DropdownMenu, ContextMenu, RowActionsMenu, Menu*',
        modern: 'Menu + MenuTrigger + MenuPopover + MenuList + MenuItem',
        status: 'direct',
        note: 'Ниже показаны живые trigger-пары; content выводится через portal.',
      },
      {
        legacy: 'SelectionPopover, ItemActions',
        modern: 'Popover / Menu композиция',
        status: 'compose',
        note: 'Готового App-адаптера нет, но требуемые primitives уже доступны.',
      },
      {
        legacy: 'Spinner, NotificationDot, FileTypeIcon',
        modern: 'Spinner, Badge/CounterBadge, Fluent icons',
        status: 'compose',
        note: 'Spinner — прямая замена; смысл dot и MIME-маппинг остаются решением продукта.',
      },
      {
        legacy: 'CspHotToaster',
        modern: 'AppToastProvider + useAppToast',
        status: 'direct',
        note: 'Новый provider работает на Fluent-маршрутах; на этой странице он уже активен.',
      },
      {
        legacy: 'ConfirmationDialogHost, confirmAction / alertAction / promptAction',
        modern: 'AppDialog (декларативно)',
        status: 'legacy',
        note: 'Императивного App-confirm API пока нет; это явный функциональный gap.',
      },
    ],
  },
  {
    title: 'Оболочка и доменные утилиты',
    legacySource: 'components/{RootSidebar,UserMenu,scroll,shared}',
    items: [
      {
        legacy: 'ThemeApplier',
        modern: 'FluentThemeProvider',
        status: 'bridge',
        note: 'Оба нужны одновременно: первый обслуживает legacy CSS, второй — Fluent-тему и portals.',
      },
      {
        legacy: 'RootSidebar, SidebarHeader/Button, UserMenu, SystemMetricsWidget',
        modern: 'Nav / Avatar + Menu / Card + ProgressBar',
        status: 'compose',
        note: 'Это app-specific shell, а не глобальные Fluent App-компоненты.',
      },
      {
        legacy: 'ScrollOverlay, ScrollBar, ScrollThumb, ScrollContainer',
        modern: 'нативный scroll + CSS',
        status: 'legacy',
        note: 'Публичного Fluent-заменителя нет; ScrollContainer даже не экспортируется из public barrel.',
      },
      {
        legacy: 'MarkdownSurface, MermaidDiagram, TextHighlighter, StepCard, PlatformMark',
        modern: 'доменные components поверх Fluent primitives',
        status: 'legacy',
        note: 'Их не следует выдавать за базовые UI-компоненты: это контентные или брендовые паттерны.',
      },
    ],
  },
];

export const ComponentRelationshipMap = () => (
  <section className={styles.map} id="comparison-map" aria-labelledby="comparison-map-title">
    <div className={styles.mapHeading}>
      <div>
        <h3 id="comparison-map-title">Карта соответствий всех глобальных компонентов</h3>
        <p>
          Это не список «всё уже мигрировано». Он показывает, где есть прямая замена, где нужен Fluent-composition,
          какой код остаётся мостом и какие функции честно остаются legacy.
        </p>
      </div>
      <div className={styles.legend} aria-label="Статусы соответствий">
        {(Object.keys(statusMeta) as MappingStatus[]).map((status) => (
          <AppStatusBadge key={status} tone={statusMeta[status].tone}>{statusMeta[status].label}</AppStatusBadge>
        ))}
      </div>
    </div>

    <div className={styles.groups}>
      {mappingGroups.map((group) => (
        <section className={styles.group} key={group.title}>
          <header className={styles.groupHeading}>
            <h4>{group.title}</h4>
            <code>{group.legacySource}</code>
          </header>
          <div className={styles.columnLabels} aria-hidden="true">
            <span>Legacy API</span>
            <span>Новый вариант</span>
            <span>Статус и решение</span>
          </div>
          <dl className={styles.rows}>
            {group.items.map((item) => {
              const meta = statusMeta[item.status];
              return (
                <div className={styles.row} key={item.legacy}>
                  <dt data-label="Legacy API"><code>{item.legacy}</code></dt>
                  <dd data-label="Новый вариант"><code>{item.modern}</code></dd>
                  <dd className={styles.resolution} data-label="Статус и решение">
                    <AppStatusBadge tone={meta.tone}>{meta.label}</AppStatusBadge>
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
