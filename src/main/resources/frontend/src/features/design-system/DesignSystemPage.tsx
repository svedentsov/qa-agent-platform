import { useEffect, useMemo, useRef, useState } from 'react';
import { Bell, ExternalLink, Plus, RotateCcw, X } from 'lucide-react';
import {
  Badge,
  Button,
  Checkbox,
  Heading,
  Input,
  Select,
  Textarea,
  type BadgeVariant,
} from '../../components/elements';
import { Field } from '../../components/FormFields';
import { DateField, type IsoDate } from '../../components/DateField';
import { SearchInput } from '../../components/SearchInput';
import { Tabs } from '../../components/Tabs';
import { DetailsDrawer } from '../../components/details-drawer';
import { Modal } from '../../components/Modal';
import { Tooltip } from '../../components/Tooltip';
import { FeedbackBanner, PageState, type PageStateKind } from '../../components/feedback';
import { usePlatformToast } from '../../components/toast';
import { SectionHeader, SidebarLayoutShell, SidebarToggleButton } from '../../components/containers';
import { NavigationList } from '../../components/navigation-list';
import type { NavigationListEntry } from '../../components/navigation-list';
import { ProjectSidebarHeader } from '../../components/project-sidebar/molecules/ProjectSidebarHeader';
import projectSidebarStyles from '../../components/project-sidebar/styles/ProjectSidebar.module.css';
import { DataTable, type ColumnDef } from '../../components/table';
import { ComponentComparisonBoard } from './ComponentComparisonBoard';
import { ComponentRelationshipMap } from './ComponentRelationshipMap';
import { DataWorkflowComparison } from './DataWorkflowComparison';
import { PlatformComponentsGallery } from './PlatformComponentsGallery';
import styles from './DesignSystemPage.module.css';

type PreviewState = 'loading' | 'empty' | 'no-results' | 'error';

const designSystemSections = [
  { id: 'comparison', label: 'Компонентные контракты' },
  { id: 'comparison-data', label: 'Таблицы и фильтры' },
  { id: 'comparison-map', label: 'Карта контрактов' },
  { id: 'foundations', label: 'Основы' },
  { id: 'controls', label: 'Действия и поля' },
  { id: 'feedback', label: 'Обратная связь' },
  { id: 'navigation', label: 'Навигация' },
  { id: 'data', label: 'Данные и фильтры' },
  { id: 'overlays', label: 'Оверлеи' },
  { id: 'catalog', label: 'Полный каталог' },
] as const;

type DesignSystemSectionId = (typeof designSystemSections)[number]['id'];

const isDesignSystemSectionId = (value: string): value is DesignSystemSectionId => (
  designSystemSections.some((section) => section.id === value)
);

type CatalogItem = {
  id: string;
  name: string;
  layer: string;
  status: string;
  tone: BadgeVariant;
  purpose: string;
  source: string;
};

const catalogItems: CatalogItem[] = [
  {
    id: 'page-header',
    name: 'PageHeader + SectionHeader',
    layer: 'Структура',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Заголовки рабочей страницы и секции с действиями и контекстом.',
    source: 'components/containers',
  },
  {
    id: 'filters',
    name: 'DataTableToolbar + FilterControlsPanel',
    layer: 'Фильтрация',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Панель поиска и подписанных фильтров для рабочих таблиц.',
    source: 'components/table-toolbar',
  },
  {
    id: 'data-table',
    name: 'DataTable',
    layer: 'Данные',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Сортировка, выбор строк, pagination и адаптивные карточки.',
    source: 'components/table',
  },
  {
    id: 'status-badge',
    name: 'Badge',
    layer: 'Обратная связь',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Семантический статус с нейтральными и сигнальными вариантами.',
    source: 'components/elements/Badge.tsx',
  },
  {
    id: 'page-state',
    name: 'PageState + FeedbackBanner',
    layer: 'Обратная связь',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Loading, empty, error, denied и контекстные сообщения.',
    source: 'components/feedback',
  },
  {
    id: 'overlays',
    name: 'Modal + DetailsDrawer',
    layer: 'Оверлеи',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Диалог подтверждения и панель деталей с управлением фокусом.',
    source: 'components/Modal.tsx · components/details-drawer/DetailsDrawer.tsx',
  },
  {
    id: 'floating-surfaces',
    name: 'Popover + Tooltip + Menu',
    layer: 'Оверлеи',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Немодальные подсказки, меню и плавающие поверхности.',
    source: 'components/{Popover,Tooltip,menu}',
  },
  {
    id: 'date-field',
    name: 'DateField',
    layer: 'Поля',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Нативная дата с ISO-контрактом и доступной валидацией.',
    source: 'components/DateField.tsx',
  },
  {
    id: 'toast',
    name: 'Platform toast',
    layer: 'Обратная связь',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Контекстные provider-free уведомления с действием.',
    source: 'components/toast/platformToast.tsx',
  },
  {
    id: 'elements',
    name: 'elements/*',
    layer: 'Элементы',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Button, Input, Select, Textarea, Checkbox, Badge и Heading.',
    source: 'components/elements',
  },
  {
    id: 'navigation',
    name: 'Tabs, ToggleGroup, NavigationList',
    layer: 'Навигация',
    status: 'Канонический',
    tone: 'success',
    purpose: 'Переиспользуемые паттерны секционной и боковой навигации.',
    source: 'components/{Tabs,toggle-group,navigation-list}',
  },
  {
    id: 'domain-organisms',
    name: 'RootSidebar, UserMenu, MarkdownSurface',
    layer: 'Доменный',
    status: 'Композиция',
    tone: 'info',
    purpose: 'Продуктовые организмы, собранные поверх глобальных компонентов.',
    source: 'components',
  },
];

const foundationColors = [
  { name: 'Фон', token: '--background', className: styles.colorBackground },
  { name: 'Поверхность', token: '--card', className: styles.colorCard },
  { name: 'Основной текст', token: '--foreground', className: styles.colorForeground },
  { name: 'Основное действие', token: '--primary', className: styles.colorPrimary },
  { name: 'Вторичная поверхность', token: '--secondary', className: styles.colorSecondary },
  { name: 'Успех', token: '--success', className: styles.colorSuccess },
  { name: 'Предупреждение', token: '--warning', className: styles.colorWarning },
  { name: 'Ошибка', token: '--destructive', className: styles.colorDestructive },
];

const pageStateCopy: Record<PreviewState, { title: string; description: string }> = {
  loading: {
    title: 'Загружаем данные',
    description: 'Состояние загрузки занимает доступную рабочую область.',
  },
  empty: {
    title: 'Пока нет записей',
    description: 'Пустой экран подсказывает, что появится после первого действия.',
  },
  'no-results': {
    title: 'Нет совпадений',
    description: 'Сбросьте или измените условия поиска.',
  },
  error: {
    title: 'Не удалось получить данные',
    description: 'Состояние ошибки объясняет проблему и оставляет путь к восстановлению.',
  },
};

const previewKind = (state: PreviewState): PageStateKind => (
  state === 'no-results' ? 'empty' : state
);

const normalize = (value: string) => value.toLocaleLowerCase('ru-RU');

export const DesignSystemPage = () => {
  const { notify } = usePlatformToast();
  const pageRef = useRef<HTMLDivElement>(null);
  const [agentName, setAgentName] = useState('Анализатор регрессий');
  const [agentCategory, setAgentCategory] = useState('testing');
  const [agentDescription, setAgentDescription] = useState('Проверяет изменения и помогает выбрать набор тестов.');
  const [isEnabled, setIsEnabled] = useState(true);
  const [searchPreview, setSearchPreview] = useState('');
  const [exampleDate, setExampleDate] = useState<IsoDate | null>('2026-08-13');
  const [previewState, setPreviewState] = useState<PreviewState>('empty');
  const [navigationTab, setNavigationTab] = useState('overview');
  const [catalogQuery, setCatalogQuery] = useState('');
  const [catalogLayer, setCatalogLayer] = useState('all');
  const [catalogSort, setCatalogSort] = useState({ field: 'name', desc: false });
  const [isDialogOpen, setIsDialogOpen] = useState(false);
  const [isDrawerOpen, setIsDrawerOpen] = useState(false);
  const [selectedComponent, setSelectedComponent] = useState<CatalogItem>(catalogItems[0]);
  const [activeContentsSection, setActiveContentsSection] = useState<DesignSystemSectionId>('comparison');
  const [contentsQuery, setContentsQuery] = useState('');

  const contentsItems = useMemo<NavigationListEntry[]>(() => (
    designSystemSections.map((section) => ({
      id: section.id,
      title: section.label,
      href: `#${section.id}`,
    }))
  ), []);

  useEffect(() => {
    const syncActiveSectionWithHash = () => {
      const sectionId = window.location.hash.slice(1);
      if (isDesignSystemSectionId(sectionId)) setActiveContentsSection(sectionId);
    };

    syncActiveSectionWithHash();
    window.addEventListener('hashchange', syncActiveSectionWithHash);

    if (!('IntersectionObserver' in window) || !pageRef.current) {
      return () => window.removeEventListener('hashchange', syncActiveSectionWithHash);
    }

    const observer = new IntersectionObserver((entries) => {
      const activeEntry = entries
        .filter((entry) => entry.isIntersecting && isDesignSystemSectionId(entry.target.id))
        .sort((left, right) => (
          Math.abs(left.boundingClientRect.top) - Math.abs(right.boundingClientRect.top)
        ))[0];
      const sectionId = activeEntry?.target.id;
      if (sectionId && isDesignSystemSectionId(sectionId)) setActiveContentsSection(sectionId);
    }, {
      root: pageRef.current,
      rootMargin: '-8% 0px -72% 0px',
      threshold: 0,
    });

    designSystemSections.forEach((section) => {
      const target = document.getElementById(section.id);
      if (target) observer.observe(target);
    });

    return () => {
      window.removeEventListener('hashchange', syncActiveSectionWithHash);
      observer.disconnect();
    };
  }, []);

  const filteredCatalogItems = useMemo(() => {
    const query = normalize(catalogQuery.trim());
    return catalogItems.filter((item) => {
      const isMatchingLayer = catalogLayer === 'all' || item.layer === catalogLayer;
      const searchable = [item.name, item.layer, item.status, item.purpose, item.source]
        .map(normalize)
        .join(' ');
      return isMatchingLayer && (!query || searchable.includes(query));
    });
  }, [catalogLayer, catalogQuery]);

  const catalogColumns = useMemo<ColumnDef<CatalogItem>[]>(() => [
    {
      key: 'name',
      label: 'Компонент',
      width: 'minmax(250px, 1.5fr)',
      sortable: true,
      visible: true,
      order: 0,
      render: (item) => (
        <span className={styles.componentCell}>
          <strong>{item.name}</strong>
          <span>{item.purpose}</span>
        </span>
      ),
    },
    {
      key: 'layer',
      label: 'Слой',
      width: 'minmax(130px, 0.7fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: (item) => <Badge variant="neutral">{item.layer}</Badge>,
    },
    {
      key: 'status',
      label: 'Статус',
      width: 'minmax(135px, 0.7fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: (item) => <Badge variant={item.tone}>{item.status}</Badge>,
    },
    {
      key: 'source',
      label: 'Источник',
      width: 'minmax(225px, 1fr)',
      sortable: true,
      visible: true,
      order: 3,
      render: (item) => <code className={styles.sourcePath}>{item.source}</code>,
    },
  ], []);

  const resetCatalogFilters = () => {
    setCatalogQuery('');
    setCatalogLayer('all');
  };

  const showToast = () => {
    notify('Каталог готов к использованию', {
      body: 'Уведомление использует единый CSP-safe platform toaster.',
      intent: 'success',
      actionLabel: 'Перейти к обратной связи',
      onAction: () => document.getElementById('feedback')?.scrollIntoView({ block: 'start' }),
    });
  };

  const handleContentsNavigate = (sectionId: string) => {
    if (!isDesignSystemSectionId(sectionId)) return;
    setActiveContentsSection(sectionId);
    window.history.replaceState(null, '', `#${sectionId}`);
    const target = document.getElementById(sectionId);
    if (target && typeof target.scrollIntoView === 'function') {
      const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
      target.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' });
    }
  };

  const selectedStateCopy = pageStateCopy[previewState];

  return (
    <div className={styles.page} data-design-system-page="true">
      <SidebarLayoutShell
        className={styles.catalogShell}
        workspaceClassName={styles.shellWorkspace}
        contentClassName={styles.shellContent}
        persistenceKey="design-system-sections"
        header={(
          <SectionHeader
            isPageHeader
            icon={<SidebarToggleButton sidebarLabel="разделы каталога" />}
            title={<Heading level={1}>Дизайн-система</Heading>}
            actions={(
              <Button variant="outline" icon={<Bell size={16} aria-hidden="true" />} onClick={showToast}>
                Показать уведомление
              </Button>
            )}
          />
        )}
        sidebar={(
          <aside
            className={`${projectSidebarStyles.sidebar} ${styles.contentsRail}`}
            aria-labelledby="design-system-contents-title"
          >
            <ProjectSidebarHeader
              title="Разделы каталога"
              titleId="design-system-contents-title"
              layout="searchAction"
              searchValue={contentsQuery}
              onSearchChange={setContentsQuery}
              searchPlaceholder="Поиск разделов..."
              searchAriaLabel="Поиск по оглавлению"
            />
            <nav className={styles.contentsNavigation} aria-label="Оглавление дизайн-системы">
              <NavigationList
                items={contentsItems}
                isLoading={false}
                activeItemId={activeContentsSection}
                searchTerm={contentsQuery}
                density="compact"
                titleTypography="compact"
                showItemActions={false}
                showItemContextMenu={false}
                emptyLabel="Разделов пока нет."
                emptySearchLabel="Разделы не найдены."
                highlightCacheKey="design-system-contents"
                getItemUrl={(item) => item.href}
                onNavigate={handleContentsNavigate}
              />
            </nav>
          </aside>
        )}
      >
        <div ref={pageRef} className={styles.catalogScroll}>
          <div className={styles.pageContent}>
            <div className={styles.catalogContent}>
              <div className={styles.summaryRail}>
                <div className={styles.summaryCopy}>
                  <Badge variant="success">Глобальный UI — стандарт проекта</Badge>
                  <p>
                    Страница показывает реальные компоненты приложения и их канонические контракты.
                    Новые поверхности используют глобальные токены и этот общий набор.
                  </p>
                </div>
                <dl className={styles.tokenSummary} aria-label="Ключевые глобальные токены">
                  <div><dt>Ритм</dt><dd>8 px</dd></div>
                  <div><dt>Контролы</dt><dd>32 px</dd></div>
                  <div><dt>Touch target</dt><dd>44 px</dd></div>
                  <div><dt>Радиус</dt><dd>8 px</dd></div>
                </dl>
              </div>

              <section className={styles.section} id="comparison">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Компонентные контракты</h2>
                    <p>
                      Живые базовые и составные примеры показывают один глобальный UI-слой в разных контекстах.
                      Состояния соседних стендов независимы и пригодны для ручной проверки поведения.
                    </p>
                  </div>
                  <code className={styles.sourcePath}>components/*</code>
                </div>
                <ComponentComparisonBoard />
                <DataWorkflowComparison />
                <ComponentRelationshipMap />
              </section>

              <section className={styles.section} id="foundations">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Основы</h2>
                    <p>Семантические токены из глобальной темы поддерживают светлый и тёмный режимы.</p>
                  </div>
                  <code className={styles.sourcePath}>src/index.css</code>
                </div>

                <div className={styles.foundationGrid}>
                  <div className={styles.foundationBlock}>
                    <h3>Цветовые роли</h3>
                    <div className={styles.colorTokens}>
                      {foundationColors.map((color) => (
                        <div className={styles.colorToken} key={color.token}>
                          <span className={[styles.colorSwatch, color.className].join(' ')} aria-hidden="true" />
                          <span>{color.name}</span>
                          <code>{color.token}</code>
                        </div>
                      ))}
                    </div>
                  </div>

                  <div className={styles.foundationBlock}>
                    <h3>Ритм и геометрия</h3>
                    <div className={styles.spacingScale} aria-label="Шкала отступов">
                      {[4, 8, 12, 16, 24, 32].map((spacing) => (
                        <div className={styles.spacingToken} key={spacing}>
                          <span className={[styles.spacingBar, styles[`spacing${spacing}`]].join(' ')} />
                          <span>{spacing}</span>
                        </div>
                      ))}
                    </div>
                    <p className={styles.foundationNote}>
                      Базовый шаг — 8 px; для компактных связок допустимы 4 px. Минимальная интерактивная
                      область на touch-устройствах — 44 px.
                    </p>
                  </div>
                </div>

                <div className={styles.typeSpecimen}>
                  <div>
                    <strong className={styles.typeTitle}>Служебная иерархия</strong>
                    <span>Заголовки и метаданные строятся весом, контрастом и расстоянием, а не декором.</span>
                  </div>
                  <div className={styles.typeScale}>
                    <span className={styles.typeXs}>12 px — метаданные</span>
                    <span className={styles.typeSm}>14 px — элементы управления</span>
                    <span>16 px — основной текст</span>
                    <code>agent-runtime.task-123</code>
                  </div>
                </div>
              </section>

              <section className={styles.section} id="controls">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Действия и поля</h2>
                    <p>Глобальные элементы формируют единый доступный контракт для рабочих экранов.</p>
                  </div>
                  <code className={styles.sourcePath}>components/elements · FormFields</code>
                </div>

                <div className={styles.specimen}>
                  <div className={styles.specimenHeading}>
                    <h3>Кнопки</h3>
                    <p>Одно основное действие на контекст; нейтральные действия не конкурируют с ним цветом.</p>
                  </div>
                  <div className={styles.buttonRow}>
                    <Button variant="primary" icon={<Plus size={16} aria-hidden="true" />}>Создать</Button>
                    <Button variant="secondary">Сохранить черновик</Button>
                    <Tooltip content="Подсказка доступна и с клавиатуры" inline>
                      <Button variant="ghost">Второстепенное действие</Button>
                    </Tooltip>
                    <Button variant="ghost" icon={<X size={16} aria-hidden="true" />}>Отменить</Button>
                    <Button variant="secondary" disabled>Недоступно</Button>
                  </div>
                </div>

                <div className={styles.specimen}>
                  <div className={styles.specimenHeading}>
                    <h3>Поля формы</h3>
                    <p>Label, обязательность, валидация и состояние элемента живут в одном контракте.</p>
                  </div>
                  <div className={styles.fieldsGrid}>
                    <Field label="Название агента" required>
                      <Input value={agentName} onChange={(event) => setAgentName(event.target.value)} />
                    </Field>
                    <Field label="Категория">
                      <Select
                        value={agentCategory}
                        onChange={(event) => setAgentCategory(event.target.value)}
                        options={[
                          { value: 'testing', label: 'Тестирование' },
                          { value: 'analytics', label: 'Аналитика' },
                          { value: 'security', label: 'Безопасность' },
                        ]}
                      />
                    </Field>
                    <Field label="Описание">
                      <Textarea
                        value={agentDescription}
                        onChange={(event) => setAgentDescription(event.target.value)}
                        autoResize
                      />
                    </Field>
                    <div className={styles.fieldStack}>
                      <Checkbox checked={isEnabled} onChange={(event) => setIsEnabled(event.target.checked)}>
                        Агент активен
                      </Checkbox>
                      <SearchInput
                        aria-label="Поиск в каталоге"
                        placeholder="Поиск"
                        value={searchPreview}
                        onChange={setSearchPreview}
                      />
                    </div>
                    <DateField
                      label="Дата проверки"
                      value={exampleDate}
                      onChange={setExampleDate}
                    />
                  </div>
                </div>
              </section>

              <section className={styles.section} id="feedback">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Обратная связь</h2>
                    <p>Статус сопровождается текстом; загрузка, ошибка и пустое состояние имеют общий паттерн.</p>
                  </div>
                  <code className={styles.sourcePath}>components/feedback · components/toast</code>
                </div>

                <div className={styles.specimen}>
                  <div className={styles.specimenHeading}>
                    <h3>Статусы и уведомления</h3>
                    <p>Хроматические цвета зарезервированы для смысла, а не украшения.</p>
                  </div>
                  <div className={styles.statusRow}>
                    <Badge variant="neutral">Черновик</Badge>
                    <Badge variant="info">В работе</Badge>
                    <Badge variant="success">Готово</Badge>
                    <Badge variant="warning">Нужна проверка</Badge>
                    <Badge variant="danger">Ошибка</Badge>
                  </div>
                  <FeedbackBanner
                    tone="warning"
                    title="Изменение ещё не опубликовано"
                    body="Перед публикацией проверьте связанные сценарии."
                    actions={<Button variant="outline" size="small" onClick={showToast}>Показать toast</Button>}
                  />
                </div>

                <div className={styles.specimen}>
                  <div className={styles.specimenHeading}>
                    <h3>Состояния страницы</h3>
                    <p>Переключите пример, чтобы увидеть один и тот же компонент в разных состояниях.</p>
                  </div>
                  <Tabs
                    ariaLabel="Пример состояний страницы"
                    activeTab={previewState}
                    onChange={(value) => setPreviewState(value as PreviewState)}
                    tabs={[
                      { id: 'loading', label: 'Загрузка' },
                      { id: 'empty', label: 'Пусто' },
                      { id: 'no-results', label: 'Нет результатов' },
                      { id: 'error', label: 'Ошибка' },
                    ]}
                  />
                  <div className={styles.pageStateCanvas}>
                    <PageState
                      kind={previewKind(previewState)}
                      title={selectedStateCopy.title}
                      description={selectedStateCopy.description}
                      variant="compact"
                      onRetry={previewState === 'error' ? () => setPreviewState('empty') : undefined}
                      retryLabel="Вернуть пустое состояние"
                    />
                  </div>
                </div>
              </section>

              <section className={styles.section} id="navigation">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Навигация</h2>
                    <p>Tabs переключает связанное содержимое внутри одного рабочего контекста.</p>
                  </div>
                  <code className={styles.sourcePath}>components/Tabs.tsx</code>
                </div>
                <Tabs
                  ariaLabel="Пример навигации по рабочему пространству"
                  activeTab={navigationTab}
                  onChange={setNavigationTab}
                  tabs={[
                    { id: 'overview', label: 'Обзор' },
                    { id: 'checks', label: 'Проверки' },
                    { id: 'history', label: 'История' },
                  ]}
                />
                <div className={styles.navigationPreview} role="status">
                  <strong>
                    {navigationTab === 'overview'
                      ? 'Сводка рабочего пространства'
                      : navigationTab === 'checks'
                        ? 'Список проверок'
                        : 'История изменений'}
                  </strong>
                  <span>Содержимое меняется без ухода со страницы.</span>
                </div>
              </section>

              <section className={styles.section} id="data">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Данные и фильтры</h2>
                    <p>Общие компоненты объединяют фильтрацию, таблицу, responsive-поведение и открытие деталей.</p>
                  </div>
                  <code className={styles.sourcePath}>table-toolbar · DataTable</code>
                </div>

                <div className={styles.catalogFilters} role="search" aria-label="Фильтры каталога компонентов">
                  <div className={styles.catalogFilterFields}>
                    <Field label="Поиск" hint="Название, назначение или путь исходника.">
                      <SearchInput
                        aria-label="Поиск компонента"
                        placeholder="Например, drawer"
                        value={catalogQuery}
                        onChange={setCatalogQuery}
                      />
                    </Field>
                    <Field label="Слой">
                      <Select
                        aria-label="Слой компонента"
                        value={catalogLayer}
                        onChange={(event) => setCatalogLayer(event.target.value)}
                        options={[
                          { value: 'all', label: 'Все слои' },
                          { value: 'Структура', label: 'Структура' },
                          { value: 'Фильтрация', label: 'Фильтрация' },
                          { value: 'Данные', label: 'Данные' },
                          { value: 'Обратная связь', label: 'Обратная связь' },
                          { value: 'Оверлеи', label: 'Оверлеи' },
                          { value: 'Поля', label: 'Поля' },
                          { value: 'Элементы', label: 'Элементы' },
                          { value: 'Навигация', label: 'Навигация' },
                          { value: 'Доменный', label: 'Доменный' },
                        ]}
                      />
                    </Field>
                  </div>
                  <div className={styles.catalogFilterMeta}>
                    <Badge variant={catalogQuery || catalogLayer !== 'all' ? 'info' : 'neutral'}>
                      {filteredCatalogItems.length} компонентов
                    </Badge>
                    <Button
                      variant="ghost"
                      icon={<RotateCcw size={16} aria-hidden="true" />}
                      onClick={resetCatalogFilters}
                    >
                      Сбросить
                    </Button>
                  </div>
                </div>

                <div className={styles.dataGridWrap}>
                  <DataTable
                    ariaLabel="Каталог глобальных компонентов"
                    data={filteredCatalogItems}
                    columns={catalogColumns}
                    getItemId={(item) => item.id}
                    getRowLabel={(item) => item.name}
                    onRowClick={(item) => {
                      setSelectedComponent(item);
                      setIsDrawerOpen(true);
                    }}
                    responsiveCards
                    sortState={catalogSort}
                    onSort={(field) => setCatalogSort((current) => ({
                      field,
                      desc: current.field === field ? !current.desc : false,
                    }))}
                    pagination={false}
                    renderEmptyState={() => (
                      <PageState
                        kind="empty"
                        title="Компоненты не найдены"
                        description="Измените запрос или сбросьте фильтры."
                        variant="compact"
                        primaryAction={{ label: 'Сбросить фильтры', onClick: resetCatalogFilters }}
                      />
                    )}
                  />
                </div>
                <p className={styles.tableHint}>Выберите строку, чтобы открыть панель деталей и сохранить контекст списка.</p>
              </section>

              <section className={styles.section} id="overlays">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Оверлеи</h2>
                    <p>Modal защищает фокус для подтверждения, а DetailsDrawer показывает детали поверх текущего контекста.</p>
                  </div>
                  <code className={styles.sourcePath}>Modal · DetailsDrawer</code>
                </div>
                <div className={styles.overlayActions}>
                  <Button
                    variant="primary"
                    icon={<ExternalLink size={16} aria-hidden="true" />}
                    onClick={() => setIsDialogOpen(true)}
                  >
                    Открыть диалог
                  </Button>
                  <Button
                    variant="outline"
                    icon={<ExternalLink size={16} aria-hidden="true" />}
                    onClick={() => {
                      setSelectedComponent(catalogItems[0]);
                      setIsDrawerOpen(true);
                    }}
                  >
                    Открыть панель
                  </Button>
                </div>
              </section>

              <section className={styles.section} id="catalog">
                <div className={styles.sectionIntro}>
                  <div>
                    <h2>Полный каталог глобальных компонентов</h2>
                    <p>Все новые рабочие поверхности собираются из этого набора и глобальных семантических токенов.</p>
                  </div>
                  <Badge variant="success">Канонический</Badge>
                </div>
                <PlatformComponentsGallery />
              </section>
            </div>
          </div>
        </div>
      </SidebarLayoutShell>

      <Modal
        isOpen={isDialogOpen}
        onClose={() => setIsDialogOpen(false)}
        title="Подтверждение действия"
        footer={(
          <>
            <Button variant="outline" onClick={() => setIsDialogOpen(false)}>Отмена</Button>
            <Button
              variant="primary"
              onClick={() => {
                setIsDialogOpen(false);
                showToast();
              }}
            >
              Подтвердить
            </Button>
          </>
        )}
      >
        <p>Диалог подходит для действий, которые требуют явного решения и защищённого фокуса.</p>
      </Modal>

      <DetailsDrawer
        ariaLabel={`Компонент: ${selectedComponent.name}`}
        open={isDrawerOpen}
        onOpenChange={setIsDrawerOpen}
        modalType="modal"
        title={`Компонент: ${selectedComponent.name}`}
        actions={<Button variant="primary" onClick={() => setIsDrawerOpen(false)}>Закрыть</Button>}
      >
        <div className={styles.drawerContent}>
          <Badge variant={selectedComponent.tone}>{selectedComponent.status}</Badge>
          <strong className={styles.drawerPurpose}>{selectedComponent.purpose}</strong>
          <dl className={styles.drawerFacts}>
            <div><dt>Слой</dt><dd>{selectedComponent.layer}</dd></div>
            <div><dt>Источник</dt><dd><code className={styles.sourcePath}>{selectedComponent.source}</code></dd></div>
          </dl>
          <p>Панель сохраняет результаты поиска и фильтры в фоне.</p>
        </div>
      </DetailsDrawer>
    </div>
  );
};

export default DesignSystemPage;
