import { useRef, useState, type ReactNode } from 'react';
import {
  Archive,
  Download,
  FileText,
  Plus,
  Settings2,
  Trash2,
} from 'lucide-react';
import {
  Badge as LegacyBadge,
  Button as LegacyButton,
  Checkbox as LegacyCheckbox,
  Heading as LegacyHeading,
  Input as LegacyInput,
  Select as LegacySelect,
  Textarea as LegacyTextarea,
} from '../../components/elements';
import { FormField, FormFieldsGrid } from '../../components/FormFields';
import { SearchInput as LegacySearchInput } from '../../components/SearchInput';
import { Tabs } from '../../components/Tabs';
import { ToggleGroup, NavigationTabs } from '../../components/toggle-group';
import {
  AppHeader,
  CollapsibleSection,
  Content,
  DetailPanel,
  FormGroup,
  PageHeader,
  SectionHeader,
  SidebarLayoutShell,
  SidebarToggleButton,
} from '../../components/containers';
import { FilterSidebar } from '../../components/filter-sidebar';
import { ProjectSidebar } from '../../components/project-sidebar';
import { NavigationList, type NavigationListEntry } from '../../components/navigation-list';
import { TableOfContents, type TableOfContentsItem } from '../../components/table-of-contents';
import {
  DataTableToolbar,
  BulkActionButton,
  FilterButton,
  FilterControlsPanel,
  FilterDropdown,
  FilterField,
  FilterInput,
  FilterSelect,
  SearchInput as ToolbarSearchInput,
  TableToolbarButton,
  ViewModeToggle,
  type ViewMode,
} from '../../components/table-toolbar';
import {
  DataTable,
  InlineEditableSelect,
  MiniProgress,
  type ColumnDef,
} from '../../components/table';
import { ContextMenu, DropdownMenu, RowActionsMenu } from '../../components/menu';
import { ItemActions, SelectionPopover } from '../../components/shared/molecules';
import { MarkdownSurface, Spinner as LegacySpinner } from '../../components/shared/atoms';
import { ScrollOverlay } from '../../components/scroll';
import { Modal as LegacyModal } from '../../components/Modal';
import { ModalOverlay } from '../../components/ModalOverlay';
import { Popover as LegacyPopover } from '../../components/Popover';
import { Tooltip as LegacyTooltip } from '../../components/Tooltip';
import { alertAction, confirmAction, promptAction } from '../../components/confirmation';
import { TextHighlighter } from '../../components/TextHighlighter';
import { FileTypeIcon } from '../../components/FileTypeIcon';
import { NotificationDot } from '../../components/NotificationDot';
import { PlatformMark } from '../../components/PlatformMark';
import styles from './LegacyComponentsGallery.module.css';

type LegacyTableRow = {
  id: string;
  name: string;
  owner: string;
  updated: string;
  status: 'Готово' | 'В работе' | 'Черновик';
  progress: number;
};

type RegistryGroup = {
  title: string;
  source: string;
  status: 'live' | 'inside' | 'shell';
  components: string[];
};

const legacyTableRows: LegacyTableRow[] = [
  {
    id: 'catalog',
    name: 'Каталог компонентов',
    owner: 'Платформа',
    updated: '13.08.2026',
    status: 'В работе',
    progress: 64,
  },
  {
    id: 'tokens',
    name: 'Семантические токены',
    owner: 'Design Ops',
    updated: '12.08.2026',
    status: 'Готово',
    progress: 100,
  },
  {
    id: 'migration',
    name: 'План миграции',
    owner: 'Frontend',
    updated: '11.08.2026',
    status: 'Черновик',
    progress: 28,
  },
];

const legacyTableColumns: ColumnDef<LegacyTableRow>[] = [
  {
    key: 'name',
    label: 'Компонент',
    width: 'minmax(180px, 1.4fr)',
    sortable: true,
    visible: true,
    order: 0,
    render: (item) => <strong>{item.name}</strong>,
  },
  {
    key: 'owner',
    label: 'Владелец',
    width: 'minmax(115px, 0.8fr)',
    sortable: true,
    visible: true,
    order: 1,
  },
  {
    key: 'updated',
    label: 'Обновлено',
    width: 'minmax(110px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 2,
  },
  {
    key: 'status',
    label: 'Статус',
    width: 'minmax(100px, 0.65fr)',
    sortable: true,
    visible: true,
    order: 3,
    render: (item) => (
      <LegacyBadge variant={item.status === 'Готово' ? 'success' : item.status === 'В работе' ? 'primary' : 'neutral'}>
        {item.status}
      </LegacyBadge>
    ),
  },
  {
    key: 'progress',
    label: 'Прогресс',
    width: 'minmax(120px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 4,
    render: (item) => <MiniProgress value={item.progress} showValue status={item.progress === 100 ? 'completed' : 'processing'} />,
  },
];

const registryGroups: RegistryGroup[] = [
  {
    title: 'Элементы и формы',
    source: 'components/elements · FormFields · SearchInput',
    status: 'live',
    components: [
      'Button', 'Input', 'Select', 'Textarea', 'Checkbox', 'Badge', 'Heading',
      'FormField', 'FormFieldsGrid', 'SearchInput',
    ],
  },
  {
    title: 'Контейнеры и layout',
    source: 'components/containers',
    status: 'live',
    components: [
      'SectionHeader', 'FormGroup', 'CollapsibleSection', 'Content', 'PageHeader',
      'AppHeader', 'DetailPanel', 'SidebarLayoutShell', 'SidebarToggleButton',
    ],
  },
  {
    title: 'Навигация и sidebars',
    source: 'components/{Tabs,toggle-group,*sidebar*,navigation-list,table-of-contents}',
    status: 'inside',
    components: [
      'Tabs', 'ToggleGroup', 'ToggleButton', 'ToggleHighlight', 'NavigationTabs',
      'FilterSidebar', 'FilterSidebarHeader', 'FilterSidebarItemButton', 'FilterSidebarCount',
      'FilterSidebarCreateButton', 'FilterSidebarTitle', 'FilterSidebarList',
      'ProjectSidebar', 'ProjectSidebarHeader', 'ProjectSidebarList', 'ProjectSidebarCreateButton', 'ProjectSidebarMetric',
      'NavigationList', 'NavigationListItem', 'NavigationListLoading', 'NavigationListEmpty',
      'NavigationItemHeader', 'NavigationItemActions', 'NavigationItemRenameForm',
      'TableOfContents', 'TableOfContentsList', 'TableOfContentsItemComponent',
    ],
  },
  {
    title: 'Таблица и toolbar',
    source: 'components/table · components/table-toolbar',
    status: 'inside',
    components: [
      'DataTable', 'TableHeader', 'TableRow', 'TablePagination', 'TableColumnSettings',
      'ActionsMenu', 'InlineEditableSelect', 'MiniProgress', 'TableCheckbox', 'TableSortIcon',
      'TableCell', 'TableHeaderCell', 'TitleCell', 'DateCell', 'StepsCell', 'TokensCell',
      'AuthorCell', 'SelectionRect', 'DataTableToolbar', 'TableToolbarButton', 'SearchInput',
      'FilterButton', 'FilterSelect', 'FilterInput', 'BulkActionButton', 'ViewModeToggle',
      'FilterDropdown', 'FilterControlsPanel', 'FilterField',
    ],
  },
  {
    title: 'Меню, overlays и утилиты',
    source: 'components/{menu,Modal,Popover,Tooltip,scroll,shared}',
    status: 'live',
    components: [
      'Modal', 'ModalOverlay', 'Popover', 'Tooltip', 'DropdownMenu', 'ContextMenu',
      'RowActionsMenu', 'Menu', 'MenuButton', 'MenuItem', 'MenuDivider', 'MenuSection',
      'ItemActions', 'SelectionPopover', 'ScrollOverlay', 'ScrollBar', 'ScrollThumb',
      'ScrollContainer', 'Spinner', 'MarkdownSurface', 'StepCard', 'MermaidDiagram',
      'TextHighlighter', 'FileTypeIcon', 'NotificationDot', 'PlatformMark',
    ],
  },
  {
    title: 'Глобальная оболочка и hosts',
    source: 'components/{RootSidebar,UserMenu,ThemeApplier,confirmation,toaster}',
    status: 'shell',
    components: [
      'RootSidebar', 'SidebarHeader', 'SidebarButton', 'UserMenu', 'ThemeApplier',
      'SystemMetricsWidget', 'ConfirmationDialogHost', 'CspHotToaster',
    ],
  },
];

const navigationEntries: NavigationListEntry[] = [
  { id: 'legacy-entry-catalog', title: 'Каталог', description: 'Набор компонентов', timestamp: 'сейчас' },
  { id: 'legacy-entry-forms', title: 'Формы', description: 'Поля и валидация', timestamp: '12 мин' },
  { id: 'legacy-entry-overlays', title: 'Оверлеи', description: 'Диалоги и меню', timestamp: '1 ч' },
];

const tableOfContentsItems: TableOfContentsItem[] = [
  { id: 'legacy-toc-start', title: 'Обзор', href: '#legacy-navigation' },
  { id: 'legacy-toc-components', title: 'Компоненты', href: '#legacy-navigation' },
  { id: 'legacy-toc-registry', title: 'Полный реестр', href: '#legacy-registry' },
];

const registryStatus: Record<RegistryGroup['status'], string> = {
  live: 'Живой пример',
  inside: 'Раскрыт в родительском примере',
  shell: 'Уже активен в оболочке приложения',
};

const GalleryBlock = ({
  title,
  description,
  source,
  children,
}: {
  title: string;
  description: string;
  source: string;
  children: ReactNode;
}) => (
  <section className={styles.galleryBlock}>
    <div className={styles.blockHeading}>
      <div>
        <h3>{title}</h3>
        <p>{description}</p>
      </div>
      <code>{source}</code>
    </div>
    {children}
  </section>
);

export const LegacyComponentsGallery = () => {
  const [legacyName, setLegacyName] = useState('Анализатор регрессий');
  const [legacyType, setLegacyType] = useState('agent');
  const [legacyDescription, setLegacyDescription] = useState('Использует совместимые поля предыдущего UI-слоя.');
  const [legacyEnabled, setLegacyEnabled] = useState(true);
  const [legacySearch, setLegacySearch] = useState('');
  const [legacyTab, setLegacyTab] = useState('overview');
  const [legacyToggle, setLegacyToggle] = useState('list');
  const [legacyNavigationTab, setLegacyNavigationTab] = useState('components');
  const [legacyFilterId, setLegacyFilterId] = useState('all');
  const [legacyProjectId, setLegacyProjectId] = useState('library');
  const [legacyProjectSearch, setLegacyProjectSearch] = useState('');
  const [legacyNavigationId, setLegacyNavigationId] = useState<string | null>('legacy-entry-catalog');
  const [legacyTocId, setLegacyTocId] = useState('legacy-toc-components');
  const [legacyFilterValue, setLegacyFilterValue] = useState('');
  const [legacyToolbarSearch, setLegacyToolbarSearch] = useState('');
  const [legacyToolbarStatus, setLegacyToolbarStatus] = useState('all');
  const [legacyDropdownFilters, setLegacyDropdownFilters] = useState<Record<string, string | null>>({ status: 'active' });
  const [legacyViewMode, setLegacyViewMode] = useState<ViewMode>('list');
  const [legacySelectedIds, setLegacySelectedIds] = useState<Set<string>>(new Set(['catalog']));
  const [legacySortState, setLegacySortState] = useState({ field: 'name', desc: false });
  const [legacyInlineValue, setLegacyInlineValue] = useState('draft');
  const [isLegacySectionOpen, setIsLegacySectionOpen] = useState(true);
  const [isLegacyDetailVisible, setIsLegacyDetailVisible] = useState(true);
  const [isLegacyModalOpen, setIsLegacyModalOpen] = useState(false);
  const [isLegacyModalOverlayOpen, setIsLegacyModalOverlayOpen] = useState(false);
  const [isLegacyPopoverOpen, setIsLegacyPopoverOpen] = useState(false);
  const [isLegacySelectionPopoverOpen, setIsLegacySelectionPopoverOpen] = useState(false);
  const [legacyDialogFeedback, setLegacyDialogFeedback] = useState('');
  const legacyPopoverTriggerRef = useRef<HTMLDivElement>(null);

  const toggleLegacySelection = (id: string) => {
    setLegacySelectedIds((current) => {
      const next = new Set(current);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  };

  const toggleAllLegacyRows = () => {
    setLegacySelectedIds((current) => (
      current.size === legacyTableRows.length
        ? new Set()
        : new Set(legacyTableRows.map((item) => item.id))
    ));
  };

  const handleLegacySort = (field: string) => {
    setLegacySortState((current) => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  };

  const showLegacyConfirmation = async () => {
    const confirmed = await confirmAction({
      title: 'Подтвердить legacy-действие',
      message: 'Так работает общий ConfirmationDialogHost, уже смонтированный в приложении.',
      confirmLabel: 'Подтвердить',
      tone: 'warning',
    });
    setLegacyDialogFeedback(confirmed ? 'Действие подтверждено.' : 'Действие отменено.');
  };

  const showLegacyAlert = async () => {
    await alertAction({
      title: 'Legacy alert',
      message: 'Alert использует тот же глобальный host, а не нативное окно браузера.',
      closeLabel: 'Понятно',
    });
    setLegacyDialogFeedback('Alert закрыт.');
  };

  const showLegacyPrompt = async () => {
    const value = await promptAction({
      title: 'Название набора',
      message: 'Prompt также обслуживается глобальным host.',
      inputLabel: 'Название',
      defaultValue: 'Новый набор',
      confirmLabel: 'Сохранить',
    });
    setLegacyDialogFeedback(value ? `Сохранено: ${value}` : 'Ввод отменён.');
  };

  return (
    <div className={styles.gallery}>
      <div className={styles.notice}>
        <div>
          <strong>Совместимый UI-слой</strong>
          <p>
            Ниже — настоящие legacy-компоненты, а не их макеты. Для новых экранов остаётся рекомендуемым Fluent-слой,
            но здесь можно проверить API, состояния и поведение прежних строительных блоков.
          </p>
        </div>
        <span className={styles.noticeTag}>Полный каталог</span>
      </div>

      <GalleryBlock
        title="Элементы и формы"
        description="Базовые элементы, совместимые form fields и отдельный SearchInput."
        source="components/elements · FormFields · SearchInput"
      >
        <div className={styles.formPreview}>
          <div className={styles.legacyButtonRow}>
            <LegacyButton variant="primary">Основное</LegacyButton>
            <LegacyButton variant="secondary">Вторичное</LegacyButton>
            <LegacyButton variant="outline">Контур</LegacyButton>
            <LegacyButton variant="danger">Опасное</LegacyButton>
            <LegacyBadge variant="success">Готово</LegacyBadge>
            <LegacyBadge variant="neutral">Legacy</LegacyBadge>
          </div>
          <FormFieldsGrid>
            <FormField label="Название" required>
              <LegacyInput
                aria-label="Legacy название"
                value={legacyName}
                onChange={(event) => setLegacyName(event.target.value)}
              />
            </FormField>
            <FormField label="Тип">
              <LegacySelect
                aria-label="Legacy тип"
                value={legacyType}
                onChange={(event) => setLegacyType(event.target.value)}
                options={[
                  { value: 'agent', label: 'Агент' },
                  { value: 'workflow', label: 'Сценарий' },
                  { value: 'tool', label: 'Инструмент' },
                ]}
              />
            </FormField>
          </FormFieldsGrid>
          <FormGroup label="Описание" hint="FormGroup добавляет label, подсказку и ошибку.">
            <LegacyTextarea
              aria-label="Legacy описание"
              value={legacyDescription}
              onChange={(event) => setLegacyDescription(event.target.value)}
              autoResize
            />
          </FormGroup>
          <div className={styles.inlineControls}>
            <LegacyCheckbox checked={legacyEnabled} onChange={(event) => setLegacyEnabled(event.target.checked)}>
              Включён
            </LegacyCheckbox>
            <LegacySearchInput
              aria-label="Поиск legacy-компонентов"
              placeholder="Поиск legacy-компонентов"
              value={legacySearch}
              onChange={setLegacySearch}
            />
          </div>
          <LegacyHeading level={4} size="sm">Heading из legacy elements</LegacyHeading>
        </div>
      </GalleryBlock>

      <GalleryBlock
        title="Контейнеры и layout"
        description="Заголовки, panel/layout и компактный shell с рабочим переключателем sidebar."
        source="components/containers"
      >
        <div className={styles.layoutGrid}>
          <div className={styles.containerExamples}>
            <AppHeader className={styles.appHeaderExample} compact>
              <span>AppHeader · компактная оболочка</span>
            </AppHeader>
            <PageHeader
              title="PageHeader"
              subtitle="Legacy page header без sticky-позиционирования"
              level={3}
              size="sm"
              sticky={false}
              actions={<LegacyButton size="small">Действие</LegacyButton>}
            />
            <SectionHeader
              title="SectionHeader"
              subtitle="Секционный заголовок с action-slot."
              variant="bordered"
              actions={<LegacyButton size="small" variant="ghost">Изменить</LegacyButton>}
            />
            <CollapsibleSection
              title="CollapsibleSection"
              isOpen={isLegacySectionOpen}
              onToggle={() => setIsLegacySectionOpen((current) => !current)}
            >
              <p className={styles.compactCopy}>Контент этой секции появляется и скрывается через controlled API.</p>
            </CollapsibleSection>
            <Content variant="card" padding="compact" className={styles.contentExample}>
              <strong>Content</strong>
              <span>Контейнер с вариантами section/card и плотностью padding.</span>
            </Content>
          </div>
          <div className={styles.detailExample}>
            {isLegacyDetailVisible ? (
              <DetailPanel
                title="DetailPanel"
                subtitle="Статичная боковая панель"
                width="100%"
                minWidth="0"
                maxWidth="none"
                animate={false}
                onClose={() => setIsLegacyDetailVisible(false)}
              >
                <p className={styles.compactCopy}>Подходит для деталей рядом с основным содержимым.</p>
              </DetailPanel>
            ) : (
              <LegacyButton onClick={() => setIsLegacyDetailVisible(true)}>Показать DetailPanel</LegacyButton>
            )}
          </div>
        </div>
        <div className={styles.shellPreview}>
          <SidebarLayoutShell
            persistenceKey="design-system-legacy-shell-preview"
            header={(
              <header className={styles.shellHeader}>
                <SidebarToggleButton sidebarLabel="демо-панель" />
                <strong>SidebarLayoutShell</strong>
              </header>
            )}
            sidebar={<aside className={styles.shellSidebar}>Sidebar</aside>}
          >
            <main className={styles.shellContent}>Контент компактного shell</main>
          </SidebarLayoutShell>
        </div>
      </GalleryBlock>

      <GalleryBlock
        title="Навигация и sidebars"
        description="Вкладки, списки и sidebar-организмы с локальными данными."
        source="components/Tabs · toggle-group · *sidebar* · navigation-list · table-of-contents"
      >
        <div id="legacy-navigation" className={styles.navigationStack}>
          <Tabs
            tabs={[
              { id: 'overview', label: 'Обзор' },
              { id: 'forms', label: 'Формы', count: 4 },
              { id: 'overlays', label: 'Оверлеи' },
            ]}
            activeTab={legacyTab}
            onChange={setLegacyTab}
          />
          <ToggleGroup
            ariaLabel="Legacy переключатель вида"
            options={[
              { id: 'list', label: 'Список' },
              { id: 'grid', label: 'Сетка' },
            ]}
            activeOption={legacyToggle}
            onChange={setLegacyToggle}
            persistState={false}
            variant="pills"
          />
          <NavigationTabs
            title={<span className={styles.navigationTitle}>NavigationTabs</span>}
            actions={<LegacyButton size="small" variant="ghost">Добавить</LegacyButton>}
            tabs={[
              { id: 'components', label: 'Компоненты' },
              { id: 'guides', label: 'Гайды' },
            ]}
            activeTab={legacyNavigationTab}
            onChange={setLegacyNavigationTab}
            variant="underline"
          />
        </div>
        <div className={styles.sidebarGallery}>
          <div className={styles.sidebarSpecimen}>
            <FilterSidebar
              title="FilterSidebar"
              activeId={legacyFilterId}
              onSelect={setLegacyFilterId}
              onCreate={() => setLegacyFilterId('new')}
              items={[
                { id: 'all', label: 'Все элементы', count: 28 },
                { id: 'forms', label: 'Формы', count: 7 },
                { id: 'overlays', label: 'Оверлеи', count: 6 },
              ]}
            />
          </div>
          <div className={styles.sidebarSpecimen}>
            <ProjectSidebar
              title="ProjectSidebar"
              activeId={legacyProjectId}
              searchValue={legacyProjectSearch}
              onSearchChange={setLegacyProjectSearch}
              onSelect={setLegacyProjectId}
              items={[
                { id: 'library', title: 'Библиотека', href: '#legacy-navigation', description: 'Компоненты' },
                { id: 'guidelines', title: 'Правила', href: '#legacy-navigation', description: 'Гайды' },
                { id: 'migration', title: 'Миграция', href: '#legacy-navigation', description: 'Совместимость' },
              ]}
            />
          </div>
          <div className={styles.sidebarSpecimen}>
            <NavigationList
              items={navigationEntries}
              isLoading={false}
              activeItemId={legacyNavigationId}
              searchTerm=""
              onNavigate={setLegacyNavigationId}
              showItemActions={false}
              showItemContextMenu={false}
              density="compact"
            />
          </div>
          <div className={styles.sidebarSpecimen}>
            <TableOfContents
              items={tableOfContentsItems}
              activeItemId={legacyTocId}
              onItemSelect={(event, item) => {
                event.preventDefault();
                setLegacyTocId(item.id);
              }}
            />
          </div>
        </div>
      </GalleryBlock>

      <GalleryBlock
        title="Таблицы и панели фильтров"
        description="Полный практический toolbar, таблица, pagination и inline-редактирование на локальных строках."
        source="components/table-toolbar · components/table"
      >
        <div className={styles.tablePreview}>
          <DataTableToolbar
            left={(
              <div className={styles.toolbarGroup}>
                <BulkActionButton
                  icon={<Trash2 size={16} />}
                  selectedCount={legacySelectedIds.size}
                  tooltipWithSelection="Удалить {count} выбранных"
                  tooltipWithoutSelection="Выберите строки"
                  onClick={() => setLegacySelectedIds(new Set())}
                  variant="danger"
                />
                <FilterButton
                  tooltip="Фильтры"
                  active={Object.values(legacyDropdownFilters).some(Boolean)}
                  count={Object.values(legacyDropdownFilters).filter(Boolean).length}
                  onClearFilters={() => setLegacyDropdownFilters({ status: null })}
                  dropdown={(
                    <FilterDropdown
                      configs={[
                        {
                          key: 'status',
                          label: 'Статус',
                          options: [
                            { value: 'active', label: 'Активные' },
                            { value: 'draft', label: 'Черновики' },
                          ],
                        },
                      ]}
                      values={legacyDropdownFilters}
                      onChange={(key, value) => setLegacyDropdownFilters((current) => ({ ...current, [key]: value }))}
                      onClear={() => setLegacyDropdownFilters({ status: null })}
                    />
                  )}
                />
                <TableToolbarButton icon={<Settings2 size={16} />} tooltip="Настройки колонок" />
              </div>
            )}
            right={(
              <div className={styles.toolbarGroup}>
                <ViewModeToggle value={legacyViewMode} onChange={setLegacyViewMode} />
                <ToolbarSearchInput
                  aria-label="Поиск в legacy-toolbar"
                  value={legacyToolbarSearch}
                  onChange={(event) => setLegacyToolbarSearch(event.target.value)}
                  placeholder="Поиск"
                />
              </div>
            )}
          />
          <FilterControlsPanel>
            <FilterField label="Фильтр">
              <FilterInput
                aria-label="Legacy фильтр"
                value={legacyFilterValue}
                onChange={(event) => setLegacyFilterValue(event.target.value)}
                placeholder="Название"
              />
            </FilterField>
            <FilterField label="Статус">
              <FilterSelect
                aria-label="Legacy статус"
                value={legacyToolbarStatus}
                onChange={(event) => setLegacyToolbarStatus(event.target.value)}
              >
                <option value="all">Все</option>
                <option value="active">Активные</option>
                <option value="draft">Черновики</option>
              </FilterSelect>
            </FilterField>
          </FilterControlsPanel>
          <DataTable
            ariaLabel="Legacy таблица компонентов"
            data={legacyTableRows}
            columns={legacyTableColumns}
            getItemId={(item) => item.id}
            selectedIds={legacySelectedIds}
            onSelectRow={toggleLegacySelection}
            onSelectAll={toggleAllLegacyRows}
            onSelectIds={setLegacySelectedIds}
            isAllSelected={legacySelectedIds.size === legacyTableRows.length}
            isIndeterminate={legacySelectedIds.size > 0 && legacySelectedIds.size < legacyTableRows.length}
            sortState={legacySortState}
            onSort={handleLegacySort}
            pagination={{ initialPageSize: 2, pageSizeOptions: [2, 3] }}
            renderActions={(item) => (
              <RowActionsMenu
                triggerAriaLabel={`Действия: ${item.name}`}
                items={[
                  { key: 'open', label: 'Открыть', onClick: () => setLegacyDialogFeedback(`Открыт: ${item.name}`) },
                  { key: 'archive', label: 'Архивировать', onClick: () => setLegacyDialogFeedback(`Архивирован: ${item.name}`) },
                ]}
              />
            )}
          />
          <div className={styles.tableAuxiliary}>
            <span className={styles.tableAuxiliaryNote}>
              DataTable выше включает рабочую TablePagination; отдельный компонент показан в её составе.
            </span>
            <div className={styles.inlineEditableExample}>
              <span>InlineEditableSelect</span>
              <InlineEditableSelect
                value={legacyInlineValue}
                options={[
                  { value: 'draft', label: 'Черновик' },
                  { value: 'review', label: 'На проверке' },
                  { value: 'done', label: 'Готово' },
                ]}
                renderValue={(value) => value === 'draft' ? 'Черновик' : value === 'review' ? 'На проверке' : 'Готово'}
                onChange={(option) => setLegacyInlineValue(option.value)}
              />
            </div>
          </div>
        </div>
      </GalleryBlock>

      <GalleryBlock
        title="Меню, overlays и утилиты"
        description="Всплывающие поверхности работают через тот же portal-root, что и в legacy-экранах."
        source="components/menu · Modal · Popover · Tooltip · scroll · shared"
      >
        <div className={styles.overlayRows}>
          <div className={styles.legacyButtonRow}>
            <LegacyButton onClick={() => setIsLegacyModalOpen(true)}>Modal</LegacyButton>
            <LegacyButton variant="outline" onClick={() => setIsLegacyModalOverlayOpen(true)}>ModalOverlay</LegacyButton>
            <div ref={legacyPopoverTriggerRef}>
              <LegacyPopover
                isOpen={isLegacyPopoverOpen}
                onClose={() => setIsLegacyPopoverOpen(false)}
                triggerRef={legacyPopoverTriggerRef}
                trigger={<LegacyButton variant="ghost" onClick={() => setIsLegacyPopoverOpen(true)}>Popover</LegacyButton>}
              >
                <strong>Legacy Popover</strong>
                <p className={styles.compactCopy}>Откройте и закройте через Escape или click-outside.</p>
              </LegacyPopover>
            </div>
            <LegacyTooltip content="Legacy Tooltip использует #tooltip-root" position="top" inline>
              <LegacyButton variant="ghost">Tooltip</LegacyButton>
            </LegacyTooltip>
            <DropdownMenu
              triggerLabel="DropdownMenu"
              items={[
                { key: 'open', label: 'Открыть', onClick: () => setLegacyDialogFeedback('Выбрано действие меню.') },
                { key: 'archive', label: 'Архивировать', icon: <Archive size={14} />, onClick: () => setLegacyDialogFeedback('Выбрано архивирование.') },
              ]}
            />
            <RowActionsMenu
              triggerAriaLabel="RowActionsMenu: пример"
              items={[{ key: 'edit', label: 'Редактировать', onClick: () => setLegacyDialogFeedback('Выбрано редактирование.') }]}
            />
          </div>
          <div className={styles.contextAndSelection}>
            <ContextMenu
              items={[
                { key: 'copy', label: 'Копировать', onClick: () => setLegacyDialogFeedback('Скопировано.') },
                { key: 'download', label: 'Скачать', icon: <Download size={14} />, onClick: () => setLegacyDialogFeedback('Скачивание подготовлено.') },
              ]}
            >
              <div className={styles.contextTarget}>ContextMenu — нажмите правой кнопкой</div>
            </ContextMenu>
            <div className={styles.selectionAnchor}>
              <LegacyButton
                size="small"
                variant="outline"
                aria-expanded={isLegacySelectionPopoverOpen}
                onClick={() => setIsLegacySelectionPopoverOpen((current) => !current)}
              >
                Выбрано 2
              </LegacyButton>
              {isLegacySelectionPopoverOpen && (
                <SelectionPopover align="start" role="menu">
                  <button
                    type="button"
                    onClick={() => {
                      setLegacyDialogFeedback('SelectionPopover: снять выбор');
                      setIsLegacySelectionPopoverOpen(false);
                    }}
                  >
                    Снять выбор
                  </button>
                </SelectionPopover>
              )}
            </div>
            <ItemActions
              isHovered
              items={[{ key: 'open', label: 'Открыть', onClick: () => setLegacyDialogFeedback('ItemActions: открыть') }]}
            />
          </div>
          <div className={styles.dialogActions}>
            <LegacyButton size="small" onClick={showLegacyConfirmation}>confirmAction</LegacyButton>
            <LegacyButton size="small" variant="outline" onClick={showLegacyAlert}>alertAction</LegacyButton>
            <LegacyButton size="small" variant="ghost" onClick={showLegacyPrompt}>promptAction</LegacyButton>
            {legacyDialogFeedback && <span role="status">{legacyDialogFeedback}</span>}
          </div>
        </div>
        <div className={styles.utilityGrid}>
          <div className={styles.scrollPreview}>
            <ScrollOverlay keepScrollbarsVisible>
              {Array.from({ length: 12 }, (_, index) => (
                <div className={styles.scrollRow} key={index}>ScrollOverlay · строка {index + 1}</div>
              ))}
            </ScrollOverlay>
          </div>
          <div className={styles.utilityCard}>
            <div className={styles.utilityLine}>
              <LegacySpinner size={18} />
              <span>Spinner</span>
              <FileTypeIcon mimeType="application/json" />
              <FileTypeIcon mimeType="application/pdf" />
              <span className={styles.notificationExample}>Уведомления <NotificationDot /></span>
              <PlatformMark size={22} />
            </div>
            <MarkdownSurface className={styles.markdownExample}>
              <TextHighlighter highlight="legacy компоненты">Legacy компоненты могут быть показаны внутри MarkdownSurface.</TextHighlighter>
            </MarkdownSurface>
          </div>
        </div>
      </GalleryBlock>

      <div className={styles.registryHeading} id="legacy-registry">
        <div>
          <h3>Полный реестр legacy-компонентов</h3>
          <p>Родительский пример отображает вложенные атомы и молекулы; глобальные hosts уже работают вне этой страницы.</p>
        </div>
      </div>
      <div className={styles.registryGrid}>
        {registryGroups.map((group) => (
          <section className={styles.registryGroup} key={group.title}>
            <div className={styles.registryGroupHeader}>
              <div>
                <h4>{group.title}</h4>
                <code>{group.source}</code>
              </div>
              <span data-status={group.status}>{registryStatus[group.status]}</span>
            </div>
            <ul>
              {group.components.map((component) => <li key={component}><code>{component}</code></li>)}
            </ul>
          </section>
        ))}
      </div>

      <LegacyModal
        isOpen={isLegacyModalOpen}
        onClose={() => setIsLegacyModalOpen(false)}
        title="Legacy Modal"
        footer={<LegacyButton onClick={() => setIsLegacyModalOpen(false)}>Закрыть</LegacyButton>}
      >
        <p>Это живой Modal из прежнего UI-слоя с focus trap и блокировкой прокрутки.</p>
      </LegacyModal>
      <ModalOverlay
        isOpen={isLegacyModalOverlayOpen}
        onClose={() => setIsLegacyModalOverlayOpen(false)}
        title="Legacy ModalOverlay"
      >
        <p>Упрощённый overlay с тем же API закрытия.</p>
      </ModalOverlay>
    </div>
  );
};
