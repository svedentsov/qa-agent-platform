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
  Badge as PlatformBadge,
  Button as PlatformButton,
  Checkbox as PlatformCheckbox,
  Heading as PlatformHeading,
  Input as PlatformInput,
  Select as PlatformSelect,
  Textarea as PlatformTextarea,
} from '../../components/elements';
import { FormField, FormFieldsGrid } from '../../components/FormFields';
import { SearchInput as PlatformSearchInput } from '../../components/SearchInput';
import { Tabs } from '../../components/Tabs';
import {
  NavigationTabs,
  SectionNavigation,
  ToggleGroup,
  ToggleGroupNav,
} from '../../components/toggle-group';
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
import { MarkdownSurface, Spinner as PlatformSpinner } from '../../components/shared/atoms';
import { ScrollOverlay } from '../../components/scroll';
import { Modal as PlatformModal } from '../../components/Modal';
import { ModalOverlay } from '../../components/ModalOverlay';
import { Popover as PlatformPopover } from '../../components/Popover';
import { Tooltip as PlatformTooltip } from '../../components/Tooltip';
import { alertAction, confirmAction, promptAction } from '../../components/confirmation';
import { TextHighlighter } from '../../components/TextHighlighter';
import { FileTypeIcon } from '../../components/FileTypeIcon';
import { NotificationDot } from '../../components/NotificationDot';
import { PlatformMark } from '../../components/PlatformMark';
import styles from './PlatformComponentsGallery.module.css';

type PlatformTableRow = {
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

const platformTableRows: PlatformTableRow[] = [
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

const platformTableColumns: ColumnDef<PlatformTableRow>[] = [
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
      <PlatformBadge variant={item.status === 'Готово' ? 'success' : item.status === 'В работе' ? 'primary' : 'neutral'}>
        {item.status}
      </PlatformBadge>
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
      'Tabs', 'ToggleGroup', 'ToggleButton', 'ToggleHighlight', 'ToggleGroupNav', 'SectionNavigation', 'NavigationTabs',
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
      'DataTable', 'TableHeader', 'TableRow', 'TablePagination', 'TableRange', 'TableColumnSettings',
      'ActionsMenu', 'InlineEditableSelect', 'MiniProgress', 'TableCheckbox', 'TableSortIcon',
      'TableCell', 'TableHeaderCell', 'TitleCell', 'DateCell', 'StepsCell', 'TokensCell',
      'AuthorCell', 'SelectionRect', 'DataTableToolbar', 'TableToolbarButton', 'SearchInput',
      'FilterButton', 'FilterSelect', 'FilterInput', 'BulkActionButton', 'ViewModeToggle',
      'FilterDropdown', 'FilterControlsPanel', 'FilterField',
    ],
  },
  {
    title: 'Меню, overlays и утилиты',
    source: 'components/{menu,option-menu,Modal,Popover,Tooltip,scroll,shared}',
    status: 'live',
    components: [
      'Modal', 'ModalOverlay', 'Popover', 'Tooltip', 'DropdownMenu', 'ContextMenu',
      'RowActionsMenu', 'Menu', 'MenuButton', 'MenuItem', 'MenuDivider', 'MenuSection',
      'OptionMenuPanel', 'OptionMenuItem', 'OptionMenuStatePill',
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
  { id: 'platform-entry-catalog', title: 'Каталог', description: 'Набор компонентов', timestamp: 'сейчас' },
  { id: 'platform-entry-forms', title: 'Формы', description: 'Поля и валидация', timestamp: '12 мин' },
  { id: 'platform-entry-overlays', title: 'Оверлеи', description: 'Диалоги и меню', timestamp: '1 ч' },
];

const tableOfContentsItems: TableOfContentsItem[] = [
  { id: 'platform-toc-start', title: 'Обзор', href: '#platform-navigation' },
  { id: 'platform-toc-components', title: 'Компоненты', href: '#platform-navigation' },
  { id: 'platform-toc-registry', title: 'Полный реестр', href: '#platform-registry' },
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

export const PlatformComponentsGallery = () => {
  const [platformName, setPlatformName] = useState('Анализатор регрессий');
  const [platformType, setPlatformType] = useState('agent');
  const [platformDescription, setPlatformDescription] = useState('Использует канонические поля платформенного UI-слоя.');
  const [platformEnabled, setPlatformEnabled] = useState(true);
  const [platformSearch, setPlatformSearch] = useState('');
  const [platformTab, setPlatformTab] = useState('overview');
  const [platformToggle, setPlatformToggle] = useState('list');
  const [platformNavigationTab, setPlatformNavigationTab] = useState('components');
  const [platformSectionTab, setPlatformSectionTab] = useState('components');
  const [platformCompactTab, setPlatformCompactTab] = useState('summary');
  const [platformFilterId, setPlatformFilterId] = useState('all');
  const [platformProjectId, setPlatformProjectId] = useState('library');
  const [platformProjectSearch, setPlatformProjectSearch] = useState('');
  const [platformNavigationId, setPlatformNavigationId] = useState<string | null>('platform-entry-catalog');
  const [platformTocId, setPlatformTocId] = useState('platform-toc-components');
  const [platformFilterValue, setPlatformFilterValue] = useState('');
  const [platformToolbarSearch, setPlatformToolbarSearch] = useState('');
  const [platformToolbarStatus, setPlatformToolbarStatus] = useState('all');
  const [platformDropdownFilters, setPlatformDropdownFilters] = useState<Record<string, string | null>>({ status: 'active' });
  const [platformViewMode, setPlatformViewMode] = useState<ViewMode>('list');
  const [platformSelectedIds, setPlatformSelectedIds] = useState<Set<string>>(new Set(['catalog']));
  const [platformSortState, setPlatformSortState] = useState({ field: 'name', desc: false });
  const [platformInlineValue, setPlatformInlineValue] = useState('draft');
  const [isPlatformSectionOpen, setIsPlatformSectionOpen] = useState(true);
  const [isPlatformDetailVisible, setIsPlatformDetailVisible] = useState(true);
  const [isPlatformModalOpen, setIsPlatformModalOpen] = useState(false);
  const [isPlatformModalOverlayOpen, setIsPlatformModalOverlayOpen] = useState(false);
  const [isPlatformPopoverOpen, setIsPlatformPopoverOpen] = useState(false);
  const [isPlatformSelectionPopoverOpen, setIsPlatformSelectionPopoverOpen] = useState(false);
  const [platformDialogFeedback, setPlatformDialogFeedback] = useState('');
  const platformPopoverTriggerRef = useRef<HTMLDivElement>(null);

  const togglePlatformSelection = (id: string) => {
    setPlatformSelectedIds((current) => {
      const next = new Set(current);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  };

  const toggleAllPlatformRows = () => {
    setPlatformSelectedIds((current) => (
      current.size === platformTableRows.length
        ? new Set()
        : new Set(platformTableRows.map((item) => item.id))
    ));
  };

  const handlePlatformSort = (field: string) => {
    setPlatformSortState((current) => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  };

  const showPlatformConfirmation = async () => {
    const confirmed = await confirmAction({
      title: 'Подтвердить платформенное действие',
      message: 'Так работает общий ConfirmationDialogHost, уже смонтированный в приложении.',
      confirmLabel: 'Подтвердить',
      tone: 'warning',
    });
    setPlatformDialogFeedback(confirmed ? 'Действие подтверждено.' : 'Действие отменено.');
  };

  const showPlatformAlert = async () => {
    await alertAction({
      title: 'Платформенное уведомление',
      message: 'Alert использует тот же глобальный host, а не нативное окно браузера.',
      closeLabel: 'Понятно',
    });
    setPlatformDialogFeedback('Alert закрыт.');
  };

  const showPlatformPrompt = async () => {
    const value = await promptAction({
      title: 'Название набора',
      message: 'Prompt также обслуживается глобальным host.',
      inputLabel: 'Название',
      defaultValue: 'Новый набор',
      confirmLabel: 'Сохранить',
    });
    setPlatformDialogFeedback(value ? `Сохранено: ${value}` : 'Ввод отменён.');
  };

  return (
    <div className={styles.gallery}>
      <div className={styles.notice}>
        <div>
          <strong>Канонический глобальный UI-слой</strong>
          <p>
            Ниже — настоящие компоненты приложения, а не их макеты. Здесь можно проверить API, состояния,
            клавиатурное управление и поведение глобальных строительных блоков.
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
          <div className={styles.platformButtonRow}>
            <PlatformButton variant="primary">Основное</PlatformButton>
            <PlatformButton variant="secondary">Вторичное</PlatformButton>
            <PlatformButton variant="outline">Контур</PlatformButton>
            <PlatformButton variant="danger">Опасное</PlatformButton>
            <PlatformBadge variant="success">Готово</PlatformBadge>
            <PlatformBadge variant="neutral">Platform UI</PlatformBadge>
          </div>
          <FormFieldsGrid>
            <FormField label="Название" required>
              <PlatformInput
                aria-label="Название компонента"
                value={platformName}
                onChange={(event) => setPlatformName(event.target.value)}
              />
            </FormField>
            <FormField label="Тип">
              <PlatformSelect
                aria-label="Тип компонента"
                value={platformType}
                onChange={(event) => setPlatformType(event.target.value)}
                options={[
                  { value: 'agent', label: 'Агент' },
                  { value: 'workflow', label: 'Сценарий' },
                  { value: 'tool', label: 'Инструмент' },
                ]}
              />
            </FormField>
          </FormFieldsGrid>
          <FormGroup label="Описание" hint="FormGroup добавляет label, подсказку и ошибку.">
            <PlatformTextarea
              aria-label="Описание компонента"
              value={platformDescription}
              onChange={(event) => setPlatformDescription(event.target.value)}
              autoResize
            />
          </FormGroup>
          <div className={styles.inlineControls}>
            <PlatformCheckbox checked={platformEnabled} onChange={(event) => setPlatformEnabled(event.target.checked)}>
              Включён
            </PlatformCheckbox>
            <PlatformSearchInput
              aria-label="Поиск платформенных компонентов"
              placeholder="Поиск компонентов"
              value={platformSearch}
              onChange={setPlatformSearch}
            />
          </div>
          <PlatformHeading level={4} size="sm">Платформенный Heading</PlatformHeading>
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
              subtitle="Платформенный PageHeader без sticky-позиционирования"
              level={3}
              size="sm"
              sticky={false}
              actions={<PlatformButton size="small">Действие</PlatformButton>}
            />
            <SectionHeader
              title="SectionHeader"
              subtitle="Секционный заголовок с action-slot."
              variant="bordered"
              actions={<PlatformButton size="small" variant="ghost">Изменить</PlatformButton>}
            />
            <CollapsibleSection
              title="CollapsibleSection"
              isOpen={isPlatformSectionOpen}
              onToggle={() => setIsPlatformSectionOpen((current) => !current)}
            >
              <p className={styles.compactCopy}>Контент этой секции появляется и скрывается через controlled API.</p>
            </CollapsibleSection>
            <Content variant="card" padding="compact" className={styles.contentExample}>
              <strong>Content</strong>
              <span>Контейнер с вариантами section/card и плотностью padding.</span>
            </Content>
          </div>
          <div className={styles.detailExample}>
            {isPlatformDetailVisible ? (
              <DetailPanel
                title="DetailPanel"
                subtitle="Статичная боковая панель"
                width="100%"
                minWidth="0"
                maxWidth="none"
                animate={false}
                onClose={() => setIsPlatformDetailVisible(false)}
              >
                <p className={styles.compactCopy}>Подходит для деталей рядом с основным содержимым.</p>
              </DetailPanel>
            ) : (
              <PlatformButton onClick={() => setIsPlatformDetailVisible(true)}>Показать DetailPanel</PlatformButton>
            )}
          </div>
        </div>
        <div className={styles.shellPreview}>
          <SidebarLayoutShell
            persistenceKey="design-system-platform-shell-preview"
            header={(
              <header className={styles.shellHeader}>
                <SidebarToggleButton sidebarLabel="демо-панель" />
                <strong>SidebarLayoutShell</strong>
              </header>
            )}
            sidebar={<aside className={styles.shellSidebar}>Sidebar</aside>}
          >
            <div className={styles.shellContent}>Контент компактного shell</div>
          </SidebarLayoutShell>
        </div>
      </GalleryBlock>

      <GalleryBlock
        title="Навигация и sidebars"
        description="Вкладки, списки и sidebar-организмы с локальными данными."
        source="components/Tabs · toggle-group · *sidebar* · navigation-list · table-of-contents"
      >
        <div id="platform-navigation" className={styles.navigationStack}>
          <Tabs
            tabs={[
              { id: 'overview', label: 'Обзор' },
              { id: 'forms', label: 'Формы', count: 4 },
              { id: 'overlays', label: 'Оверлеи' },
            ]}
            activeTab={platformTab}
            onChange={setPlatformTab}
          />
          <ToggleGroup
            ariaLabel="Платформенный переключатель вида"
            options={[
              { id: 'list', label: 'Список' },
              { id: 'grid', label: 'Сетка' },
            ]}
            activeOption={platformToggle}
            onChange={setPlatformToggle}
            persistState={false}
            variant="pills"
          />
          <ToggleGroupNav
            activeItemId={platformSectionTab}
            ariaLabel="Пример секционной навигации"
            indicatorCacheKey="platform-gallery-section-navigation"
          >
            <ToggleGroup
              ariaLabel="Пример секционной навигации"
              options={[
                { id: 'components', label: 'Компоненты' },
                { id: 'guides', label: 'Гайды' },
                { id: 'patterns', label: 'Паттерны' },
                { id: 'tokens', label: 'Токены' },
              ]}
              activeOption={platformSectionTab}
              onChange={setPlatformSectionTab}
              persistState={false}
              semanticRole="tablist"
            />
          </ToggleGroupNav>
          <SectionNavigation
            activeItemId={platformSectionTab}
            ariaLabel="Глобальная навигация разделов"
            contentRole="tablist"
            indicatorCacheKey="platform-gallery-global-section-navigation"
            inset="none"
            mobileNavigation={(
              <PlatformSelect
                aria-label="Глобальная навигация разделов"
                options={[
                  { value: 'components', label: 'Компоненты' },
                  { value: 'guides', label: 'Гайды' },
                  { value: 'patterns', label: 'Паттерны' },
                  { value: 'tokens', label: 'Токены' },
                ]}
                value={platformSectionTab}
                onChange={(event) => setPlatformSectionTab(event.target.value)}
                selectSize="small"
              />
            )}
            actions={<PlatformButton size="small">Создать раздел</PlatformButton>}
            dataAttributes={{ 'data-design-system-section-navigation': 'true' }}
          >
            <ToggleGroup
              ariaLabel="Глобальная навигация разделов"
              options={[
                { id: 'components', label: 'Компоненты' },
                { id: 'guides', label: 'Гайды' },
                { id: 'patterns', label: 'Паттерны' },
                { id: 'tokens', label: 'Токены' },
              ]}
              activeOption={platformSectionTab}
              onChange={setPlatformSectionTab}
              persistState={false}
              semanticRole="tablist"
            />
          </SectionNavigation>
          <div id="platform-compact-navigation">
            <p className={styles.compactCopy}>
              Компактный навбар — <code>SectionNavigation density="compact"</code>.
              Высота 32 px, боковые отступы и промежуток между текстами вкладок — 8 px.
            </p>
            <section className={styles.compactNavigationPreview} aria-label="Пример компактного навбара">
              <SectionNavigation
                activeItemId={platformCompactTab}
                ariaLabel="Компактная навигация правой панели"
                density="compact"
                indicatorCacheKey="platform-gallery-compact-section-navigation"
                dataAttributes={{ 'data-design-system-section-navigation': 'compact' }}
              >
                <ToggleGroup
                  ariaLabel="Компактная навигация правой панели"
                  options={[
                    { id: 'summary', label: 'Сводка', elementId: 'platform-compact-tab-summary', ariaControls: 'platform-compact-panel-summary' },
                    { id: 'versions', label: 'Версии', elementId: 'platform-compact-tab-versions', ariaControls: 'platform-compact-panel-versions' },
                  ]}
                  activeOption={platformCompactTab}
                  onChange={setPlatformCompactTab}
                  persistState={false}
                  semanticRole="tablist"
                />
              </SectionNavigation>
              <div
                className={styles.compactNavigationPanel}
                role="tabpanel"
                id={`platform-compact-panel-${platformCompactTab}`}
                aria-labelledby={`platform-compact-tab-${platformCompactTab}`}
              >
                {platformCompactTab === 'summary' ? 'Сводка профиля' : 'История версий профиля'}
              </div>
            </section>
          </div>
          <NavigationTabs
            title={<span className={styles.navigationTitle}>NavigationTabs</span>}
            actions={<PlatformButton size="small" variant="ghost">Добавить</PlatformButton>}
            tabs={[
              { id: 'components', label: 'Компоненты' },
              { id: 'guides', label: 'Гайды' },
            ]}
            activeTab={platformNavigationTab}
            onChange={setPlatformNavigationTab}
            variant="underline"
          />
        </div>
        <div className={styles.sidebarGallery}>
          <div className={styles.sidebarSpecimen}>
            <FilterSidebar
              title="FilterSidebar"
              activeId={platformFilterId}
              onSelect={setPlatformFilterId}
              onCreate={() => setPlatformFilterId('new')}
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
              activeId={platformProjectId}
              searchValue={platformProjectSearch}
              onSearchChange={setPlatformProjectSearch}
              onSelect={setPlatformProjectId}
              items={[
                { id: 'library', title: 'Библиотека', href: '#platform-navigation', description: 'Компоненты' },
                { id: 'guidelines', title: 'Правила', href: '#platform-navigation', description: 'Гайды' },
                { id: 'migration', title: 'Миграция', href: '#platform-navigation', description: 'Совместимость' },
              ]}
            />
          </div>
          <div className={styles.sidebarSpecimen}>
            <NavigationList
              items={navigationEntries}
              isLoading={false}
              activeItemId={platformNavigationId}
              searchTerm=""
              onNavigate={setPlatformNavigationId}
              showItemActions={false}
              showItemContextMenu={false}
              density="compact"
            />
          </div>
          <div className={styles.sidebarSpecimen}>
            <TableOfContents
              items={tableOfContentsItems}
              activeItemId={platformTocId}
              onItemSelect={(event, item) => {
                event.preventDefault();
                setPlatformTocId(item.id);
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
                  selectedCount={platformSelectedIds.size}
                  tooltipWithSelection="Удалить {count} выбранных"
                  tooltipWithoutSelection="Выберите строки"
                  onClick={() => setPlatformSelectedIds(new Set())}
                  variant="danger"
                />
                <FilterButton
                  tooltip="Фильтры"
                  active={Object.values(platformDropdownFilters).some(Boolean)}
                  count={Object.values(platformDropdownFilters).filter(Boolean).length}
                  onClearFilters={() => setPlatformDropdownFilters({ status: null })}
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
                      values={platformDropdownFilters}
                      onChange={(key, value) => setPlatformDropdownFilters((current) => ({ ...current, [key]: value }))}
                      onClear={() => setPlatformDropdownFilters({ status: null })}
                    />
                  )}
                />
                <TableToolbarButton icon={<Settings2 size={16} />} tooltip="Настройки колонок" />
              </div>
            )}
            right={(
              <div className={styles.toolbarGroup}>
                <ViewModeToggle value={platformViewMode} onChange={setPlatformViewMode} />
                <ToolbarSearchInput
                  aria-label="Поиск в панели таблицы"
                  value={platformToolbarSearch}
                  onChange={setPlatformToolbarSearch}
                  placeholder="Поиск"
                />
              </div>
            )}
          />
          <FilterControlsPanel>
            <FilterField label="Фильтр">
              <FilterInput
                aria-label="Платформенный фильтр"
                value={platformFilterValue}
                onChange={(event) => setPlatformFilterValue(event.target.value)}
                placeholder="Название"
              />
            </FilterField>
            <FilterField label="Статус">
              <FilterSelect
                aria-label="Статус компонента"
                value={platformToolbarStatus}
                onChange={(event) => setPlatformToolbarStatus(event.target.value)}
              >
                <option value="all">Все</option>
                <option value="active">Активные</option>
                <option value="draft">Черновики</option>
              </FilterSelect>
            </FilterField>
          </FilterControlsPanel>
          <DataTable
            ariaLabel="Таблица платформенных компонентов"
            data={platformTableRows}
            columns={platformTableColumns}
            getItemId={(item) => item.id}
            selectedIds={platformSelectedIds}
            onSelectRow={togglePlatformSelection}
            onSelectAll={toggleAllPlatformRows}
            onSelectIds={setPlatformSelectedIds}
            isAllSelected={platformSelectedIds.size === platformTableRows.length}
            isIndeterminate={platformSelectedIds.size > 0 && platformSelectedIds.size < platformTableRows.length}
            sortState={platformSortState}
            onSort={handlePlatformSort}
            pagination={{ initialPageSize: 2, pageSizeOptions: [2, 3] }}
            renderActions={(item) => (
              <RowActionsMenu
                triggerAriaLabel={`Действия: ${item.name}`}
                items={[
                  { key: 'open', label: 'Открыть', onClick: () => setPlatformDialogFeedback(`Открыт: ${item.name}`) },
                  { key: 'archive', label: 'Архивировать', onClick: () => setPlatformDialogFeedback(`Архивирован: ${item.name}`) },
                ]}
              />
            )}
          />
          <div className={styles.tableAuxiliary}>
            <span className={styles.tableAuxiliaryNote}>
              DataTable выше включает рабочие TablePagination и параметризованный TableRange.
            </span>
            <div className={styles.inlineEditableExample}>
              <span>InlineEditableSelect</span>
              <InlineEditableSelect
                value={platformInlineValue}
                options={[
                  { value: 'draft', label: 'Черновик' },
                  { value: 'review', label: 'На проверке' },
                  { value: 'done', label: 'Готово' },
                ]}
                renderValue={(value) => value === 'draft' ? 'Черновик' : value === 'review' ? 'На проверке' : 'Готово'}
                onChange={(option) => setPlatformInlineValue(option.value)}
              />
            </div>
          </div>
        </div>
      </GalleryBlock>

      <GalleryBlock
        title="Меню, overlays и утилиты"
        description="Всплывающие поверхности работают через тот же portal-root, что и остальные экраны платформы."
        source="components/menu · Modal · Popover · Tooltip · scroll · shared"
      >
        <div className={styles.overlayRows}>
          <div className={styles.platformButtonRow}>
            <PlatformButton onClick={() => setIsPlatformModalOpen(true)}>Modal</PlatformButton>
            <PlatformButton variant="outline" onClick={() => setIsPlatformModalOverlayOpen(true)}>ModalOverlay</PlatformButton>
            <div ref={platformPopoverTriggerRef}>
              <PlatformPopover
                isOpen={isPlatformPopoverOpen}
                onClose={() => setIsPlatformPopoverOpen(false)}
                triggerRef={platformPopoverTriggerRef}
                trigger={<PlatformButton variant="ghost" onClick={() => setIsPlatformPopoverOpen(true)}>Popover</PlatformButton>}
              >
                <strong>Platform Popover</strong>
                <p className={styles.compactCopy}>Откройте и закройте через Escape или click-outside.</p>
              </PlatformPopover>
            </div>
            <PlatformTooltip content="Platform Tooltip использует #tooltip-root" position="top" inline>
              <PlatformButton variant="ghost">Tooltip</PlatformButton>
            </PlatformTooltip>
            <DropdownMenu
              triggerLabel="DropdownMenu"
              items={[
                { key: 'open', label: 'Открыть', onClick: () => setPlatformDialogFeedback('Выбрано действие меню.') },
                { key: 'archive', label: 'Архивировать', icon: <Archive size={14} />, onClick: () => setPlatformDialogFeedback('Выбрано архивирование.') },
              ]}
            />
            <RowActionsMenu
              triggerAriaLabel="RowActionsMenu: пример"
              items={[{ key: 'edit', label: 'Редактировать', onClick: () => setPlatformDialogFeedback('Выбрано редактирование.') }]}
            />
          </div>
          <div className={styles.contextAndSelection}>
            <ContextMenu
              items={[
                { key: 'copy', label: 'Копировать', onClick: () => setPlatformDialogFeedback('Скопировано.') },
                { key: 'download', label: 'Скачать', icon: <Download size={14} />, onClick: () => setPlatformDialogFeedback('Скачивание подготовлено.') },
              ]}
            >
              <div className={styles.contextTarget}>ContextMenu — нажмите правой кнопкой</div>
            </ContextMenu>
            <div className={styles.selectionAnchor}>
              <PlatformButton
                size="small"
                variant="outline"
                aria-expanded={isPlatformSelectionPopoverOpen}
                onClick={() => setIsPlatformSelectionPopoverOpen((current) => !current)}
              >
                Выбрано 2
              </PlatformButton>
              {isPlatformSelectionPopoverOpen && (
                <SelectionPopover align="start" role="menu">
                  <button
                    type="button"
                    onClick={() => {
                      setPlatformDialogFeedback('SelectionPopover: снять выбор');
                      setIsPlatformSelectionPopoverOpen(false);
                    }}
                  >
                    Снять выбор
                  </button>
                </SelectionPopover>
              )}
            </div>
            <ItemActions
              isHovered
              items={[{ key: 'open', label: 'Открыть', onClick: () => setPlatformDialogFeedback('ItemActions: открыть') }]}
            />
          </div>
          <div className={styles.dialogActions}>
            <PlatformButton size="small" onClick={showPlatformConfirmation}>confirmAction</PlatformButton>
            <PlatformButton size="small" variant="outline" onClick={showPlatformAlert}>alertAction</PlatformButton>
            <PlatformButton size="small" variant="ghost" onClick={showPlatformPrompt}>promptAction</PlatformButton>
            {platformDialogFeedback && <span role="status">{platformDialogFeedback}</span>}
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
              <PlatformSpinner size={18} />
              <span>Spinner</span>
              <FileTypeIcon mimeType="application/json" />
              <FileTypeIcon mimeType="application/pdf" />
              <span className={styles.notificationExample}>Уведомления <NotificationDot /></span>
              <PlatformMark size={22} />
            </div>
            <MarkdownSurface className={styles.markdownExample}>
              <TextHighlighter highlight="платформенные компоненты">Платформенные компоненты могут быть показаны внутри MarkdownSurface.</TextHighlighter>
            </MarkdownSurface>
          </div>
        </div>
      </GalleryBlock>

      <div className={styles.registryHeading} id="platform-registry">
        <div>
          <h3>Полный реестр платформенных компонентов</h3>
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

      <PlatformModal
        isOpen={isPlatformModalOpen}
        onClose={() => setIsPlatformModalOpen(false)}
        title="Platform Modal"
        footer={<PlatformButton onClick={() => setIsPlatformModalOpen(false)}>Закрыть</PlatformButton>}
      >
        <p>Это живой Modal из прежнего UI-слоя с focus trap и блокировкой прокрутки.</p>
      </PlatformModal>
      <ModalOverlay
        isOpen={isPlatformModalOverlayOpen}
        onClose={() => setIsPlatformModalOverlayOpen(false)}
        title="Platform ModalOverlay"
      >
        <p>Упрощённый overlay с тем же API закрытия.</p>
      </ModalOverlay>
    </div>
  );
};
