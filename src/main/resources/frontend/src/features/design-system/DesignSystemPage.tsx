import { useEffect, useMemo, useRef, useState } from 'react';
import {
  Button,
  Checkbox,
  Field,
  Input,
  MessageBar,
  MessageBarActions,
  MessageBarBody,
  SearchBox,
  Select,
  Spinner,
  Tab,
  TabList,
  Text,
  Textarea,
  Tooltip,
} from '@fluentui/react-components';
import {
  Add20Regular,
  ArrowClockwise20Regular,
  Dismiss20Regular,
  Open20Regular,
  Search20Regular,
} from '@fluentui/react-icons';
import {
  AppDataGrid,
  AppDateField,
  AppDetailsDrawer,
  AppDialog,
  AppFilterBar,
  AppFilterField,
  AppPageState,
  AppStatusBadge,
  useAppToast,
} from '../../components/fluent';
import type { AppDataGridColumn, AppStatusTone } from '../../components/fluent';
import { Heading } from '../../components/elements';
import { SectionHeader, SidebarLayoutShell, SidebarToggleButton } from '../../components/containers';
import { NavigationList } from '../../components/navigation-list';
import type { NavigationListEntry } from '../../components/navigation-list';
import { ProjectSidebarHeader } from '../../components/project-sidebar/molecules/ProjectSidebarHeader';
import projectSidebarStyles from '../../components/project-sidebar/styles/ProjectSidebar.module.css';
import { ComponentComparisonBoard } from './ComponentComparisonBoard';
import { ComponentRelationshipMap } from './ComponentRelationshipMap';
import { DataWorkflowComparison } from './DataWorkflowComparison';
import { LegacyComponentsGallery } from './LegacyComponentsGallery';
import styles from './DesignSystemPage.module.css';

type PreviewState = 'loading' | 'empty' | 'no-results' | 'error';

const designSystemSections = [
  { id: 'comparison', label: 'Сравнение слоёв' },
  { id: 'comparison-data', label: 'Таблицы и фильтры' },
  { id: 'comparison-map', label: 'Карта миграции' },
  { id: 'foundations', label: 'Основы' },
  { id: 'controls', label: 'Действия и поля' },
  { id: 'feedback', label: 'Обратная связь' },
  { id: 'navigation', label: 'Навигация' },
  { id: 'data', label: 'Данные и фильтры' },
  { id: 'overlays', label: 'Оверлеи' },
  { id: 'migration', label: 'Legacy / migration' },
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
  tone: AppStatusTone;
  purpose: string;
  source: string;
};

const catalogItems: CatalogItem[] = [
  {
    id: 'page-header',
    name: 'AppPageHeader',
    layer: 'Структура',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Единый заголовок рабочей страницы с действиями и контекстом.',
    source: 'components/fluent/AppPageHeader.tsx',
  },
  {
    id: 'filters',
    name: 'AppFilterBar + AppFilterField',
    layer: 'Фильтрация',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Панель фильтров, счётчик результатов и доступные подсказки.',
    source: 'components/fluent/AppFilterBar.tsx',
  },
  {
    id: 'data-grid',
    name: 'AppDataGrid',
    layer: 'Данные',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Сортировка, выбор строк, pagination и адаптивные карточки.',
    source: 'components/fluent/AppDataGrid.tsx',
  },
  {
    id: 'status-badge',
    name: 'AppStatusBadge',
    layer: 'Обратная связь',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Семантический статус с нейтральными и сигнальными вариантами.',
    source: 'components/fluent/AppStatusBadge.tsx',
  },
  {
    id: 'page-state',
    name: 'AppPageState',
    layer: 'Обратная связь',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Loading, empty, no-results и error для рабочих страниц.',
    source: 'components/fluent/AppPageState.tsx',
  },
  {
    id: 'overlays',
    name: 'AppDialog + AppDetailsDrawer',
    layer: 'Оверлеи',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Диалог подтверждения и панель деталей с управлением фокусом.',
    source: 'components/fluent/AppDialog.tsx',
  },
  {
    id: 'date-field',
    name: 'AppDateField',
    layer: 'Поля',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Дата в русской локали с валидацией и указанием часового пояса.',
    source: 'components/fluent/AppDateField.tsx',
  },
  {
    id: 'toast',
    name: 'AppToastProvider',
    layer: 'Обратная связь',
    status: 'Рекомендуется',
    tone: 'brand',
    purpose: 'Контекстные уведомления с действием и временем показа.',
    source: 'components/fluent/AppToastProvider.tsx',
  },
  {
    id: 'legacy-elements',
    name: 'elements/*',
    layer: 'Legacy',
    status: 'Поддерживается',
    tone: 'neutral',
    purpose: 'Button, Input, Select, Textarea, Checkbox, Badge и Heading.',
    source: 'components/elements',
  },
  {
    id: 'legacy-navigation',
    name: 'Tabs, ToggleGroup, NavigationList',
    layer: 'Legacy',
    status: 'Поддерживается',
    tone: 'neutral',
    purpose: 'Переиспользуемые паттерны навигации предыдущего слоя.',
    source: 'components/Tabs.tsx',
  },
  {
    id: 'legacy-toolbar',
    name: 'DataTableToolbar',
    layer: 'Legacy',
    status: 'Поддерживается',
    tone: 'neutral',
    purpose: 'Тулбар таблиц с поиском, фильтрами и массовыми действиями.',
    source: 'components/table-toolbar',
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

const normalize = (value: string) => value.toLocaleLowerCase('ru-RU');

export const DesignSystemPage = () => {
  const { notify } = useAppToast();
  const pageRef = useRef<HTMLDivElement>(null);
  const [agentName, setAgentName] = useState('Анализатор регрессий');
  const [agentCategory, setAgentCategory] = useState('testing');
  const [agentDescription, setAgentDescription] = useState('Проверяет изменения и помогает выбрать набор тестов.');
  const [isEnabled, setIsEnabled] = useState(true);
  const [searchPreview, setSearchPreview] = useState('');
  const [exampleDate, setExampleDate] = useState<Date | null>(new Date(2026, 7, 13));
  const [previewState, setPreviewState] = useState<PreviewState>('empty');
  const [navigationTab, setNavigationTab] = useState('overview');
  const [catalogQuery, setCatalogQuery] = useState('');
  const [catalogLayer, setCatalogLayer] = useState('all');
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
      if (isDesignSystemSectionId(sectionId)) {
        setActiveContentsSection(sectionId);
      }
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

      if (sectionId && isDesignSystemSectionId(sectionId)) {
        setActiveContentsSection(sectionId);
      }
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

  const catalogColumns = useMemo<AppDataGridColumn<CatalogItem>[]>(() => [
    {
      columnId: 'component',
      label: 'Компонент',
      minWidth: 235,
      idealWidth: 280,
      compare: (left, right) => left.name.localeCompare(right.name, 'ru'),
      renderCell: (item) => (
        <span className={styles.componentCell}>
          <Text weight="semibold">{item.name}</Text>
          <Text size={200}>{item.purpose}</Text>
        </span>
      ),
    },
    {
      columnId: 'layer',
      label: 'Слой',
      minWidth: 130,
      idealWidth: 150,
      compare: (left, right) => left.layer.localeCompare(right.layer, 'ru'),
      renderCell: (item) => <AppStatusBadge tone={item.tone}>{item.layer}</AppStatusBadge>,
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 130,
      idealWidth: 145,
      compare: (left, right) => left.status.localeCompare(right.status, 'ru'),
      renderCell: (item) => <AppStatusBadge tone={item.tone}>{item.status}</AppStatusBadge>,
    },
    {
      columnId: 'source',
      label: 'Источник',
      minWidth: 210,
      idealWidth: 270,
      renderCell: (item) => <code className={styles.sourcePath}>{item.source}</code>,
    },
  ], []);

  const handleCatalogItemClick = (item: CatalogItem) => {
    setSelectedComponent(item);
    setIsDrawerOpen(true);
  };

  const resetCatalogFilters = () => {
    setCatalogQuery('');
    setCatalogLayer('all');
  };

  const showToast = () => {
    notify('Каталог готов к использованию', {
      body: 'Уведомление использует общий AppToastProvider.',
      intent: 'success',
      actionLabel: 'Перейти к feedback',
      onAction: () => document.getElementById('feedback')?.scrollIntoView({ behavior: 'smooth', block: 'start' }),
    });
  };

  const handleContentsNavigate = (sectionId: string) => {
    if (!isDesignSystemSectionId(sectionId)) return;

    setActiveContentsSection(sectionId);
    window.history.replaceState(null, '', `#${sectionId}`);
    const target = document.getElementById(sectionId);
    if (target && typeof target.scrollIntoView === 'function') {
      target.scrollIntoView({ behavior: 'smooth', block: 'start' });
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
              <Button appearance="secondary" icon={<Open20Regular />} onClick={showToast}>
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
                <AppStatusBadge tone="brand">Fluent — стандарт для новых экранов</AppStatusBadge>
                <Text size={300}>
                  Страница показывает реальные компоненты приложения. Legacy-слой остаётся доступным для
                  совместимости, но не является направлением для нового UI.
                </Text>
              </div>
              <dl className={styles.tokenSummary} aria-label="Ключевые глобальные токены">
                <div>
                  <dt>Ритм</dt>
                  <dd>8 px</dd>
                </div>
                <div>
                  <dt>Контролы</dt>
                  <dd>32 px</dd>
                </div>
                <div>
                  <dt>Шапка</dt>
                  <dd>48 px</dd>
                </div>
                <div>
                  <dt>Радиус</dt>
                  <dd>8 px</dd>
                </div>
              </dl>
            </div>

        <section className={styles.section} id="comparison">
          <div className={styles.sectionIntro}>
            <div>
              <h2>Сравнение Fluent и legacy</h2>
              <p>
                Одинаковые сценарии показаны рядом: слева — рекомендуемый Fluent-слой, справа — совместимый legacy API.
                Таблицы остаются парой «таблица к таблице» с собственной прокруткой внутри каждого примера.
              </p>
            </div>
            <code className={styles.sourcePath}>Fluent ↔ legacy</code>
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
                <div className={styles.spacingToken}>
                  <span className={[styles.spacingBar, styles.spacing4].join(' ')} />
                  <span>4</span>
                </div>
                <div className={styles.spacingToken}>
                  <span className={[styles.spacingBar, styles.spacing8].join(' ')} />
                  <span>8</span>
                </div>
                <div className={styles.spacingToken}>
                  <span className={[styles.spacingBar, styles.spacing12].join(' ')} />
                  <span>12</span>
                </div>
                <div className={styles.spacingToken}>
                  <span className={[styles.spacingBar, styles.spacing16].join(' ')} />
                  <span>16</span>
                </div>
                <div className={styles.spacingToken}>
                  <span className={[styles.spacingBar, styles.spacing24].join(' ')} />
                  <span>24</span>
                </div>
                <div className={styles.spacingToken}>
                  <span className={[styles.spacingBar, styles.spacing32].join(' ')} />
                  <span>32</span>
                </div>
              </div>
              <p className={styles.foundationNote}>
                Базовый шаг — 8 px; для компактных связок допустимы 4 px. Контролы и строки данных
                используют высоту 32 px, стандартный радиус — 8 px.
              </p>
            </div>
          </div>

          <div className={styles.typeSpecimen}>
            <div>
              <Text size={500} weight="semibold">Служебная иерархия</Text>
              <Text size={300}>Заголовки и метаданные строятся весом, контрастом и расстоянием, а не декором.</Text>
            </div>
            <div className={styles.typeScale}>
              <Text size={200}>12 px — метаданные</Text>
              <Text size={300}>14 px — элементы управления</Text>
              <Text size={400}>16 px — основной текст</Text>
              <code>agent-runtime.task-123</code>
            </div>
          </div>
        </section>

        <section className={styles.section} id="controls">
          <div className={styles.sectionIntro}>
            <div>
              <h2>Действия и поля</h2>
              <p>Базовые Fluent-примитивы используются внутри общих адаптеров и новых рабочих экранов.</p>
            </div>
            <code className={styles.sourcePath}>@fluentui/react-components</code>
          </div>

          <div className={styles.specimen}>
            <div className={styles.specimenHeading}>
              <h3>Кнопки</h3>
              <p>Одно primary-действие на контекст; нейтральные действия не конкурируют с ним цветом.</p>
            </div>
            <div className={styles.buttonRow}>
              <Button appearance="primary" icon={<Add20Regular />}>Создать</Button>
              <Button appearance="secondary">Сохранить черновик</Button>
              <Tooltip content="Подсказка доступна и с клавиатуры" relationship="description">
                <Button appearance="subtle">Второстепенное действие</Button>
              </Tooltip>
              <Button appearance="transparent" icon={<Dismiss20Regular />}>Отменить</Button>
              <Button appearance="secondary" disabled>Недоступно</Button>
            </div>
          </div>

          <div className={styles.specimen}>
            <div className={styles.specimenHeading}>
              <h3>Поля формы</h3>
              <p>Label, обязательность, валидация и состояние элемента живут в одном доступном контракте.</p>
            </div>
            <div className={styles.fieldsGrid}>
              <Field label="Название агента" required>
                <Input
                  aria-label="Название агента"
                  value={agentName}
                  onChange={(event) => setAgentName(event.target.value)}
                />
              </Field>
              <Field label="Категория">
                <Select
                  aria-label="Категория агента"
                  value={agentCategory}
                  onChange={(event) => setAgentCategory(event.target.value)}
                >
                  <option value="testing">Тестирование</option>
                  <option value="analytics">Аналитика</option>
                  <option value="security">Безопасность</option>
                </Select>
              </Field>
              <Field label="Описание">
                <Textarea
                  aria-label="Описание агента"
                  resize="vertical"
                  value={agentDescription}
                  onChange={(event) => setAgentDescription(event.target.value)}
                />
              </Field>
              <div className={styles.fieldStack}>
                <Checkbox
                  checked={isEnabled}
                  label="Агент активен"
                  onChange={(_, data) => setIsEnabled(data.checked === true)}
                />
                <SearchBox
                  aria-label="Поиск в каталоге"
                  contentBefore={<Search20Regular />}
                  placeholder="Поиск"
                  value={searchPreview}
                  onChange={(_, data) => setSearchPreview(data.value)}
                />
              </div>
              <AppDateField
                label="Дата проверки"
                value={exampleDate}
                onChange={setExampleDate}
                showTimezoneHint={false}
              />
            </div>
          </div>
        </section>

        <section className={styles.section} id="feedback">
          <div className={styles.sectionIntro}>
            <div>
              <h2>Обратная связь и навигация</h2>
              <p>Статус всегда сопровождается текстом; загрузка, ошибка и пустое состояние имеют общий паттерн.</p>
            </div>
            <code className={styles.sourcePath}>components/fluent</code>
          </div>

          <div className={styles.specimen}>
            <div className={styles.specimenHeading}>
              <h3>Статусы и уведомления</h3>
              <p>Хроматические цвета зарезервированы для смысла, а не украшения.</p>
            </div>
            <div className={styles.statusRow}>
              <AppStatusBadge tone="neutral">Черновик</AppStatusBadge>
              <AppStatusBadge tone="informative">В работе</AppStatusBadge>
              <AppStatusBadge tone="success">Готово</AppStatusBadge>
              <AppStatusBadge tone="warning">Нужна проверка</AppStatusBadge>
              <AppStatusBadge tone="danger">Ошибка</AppStatusBadge>
              <Spinner size="small" label="Загрузка" />
            </div>
            <MessageBar intent="warning" className={styles.messageBar}>
              <MessageBarBody>
                Изменение ещё не опубликовано. Перед публикацией проверьте связанные сценарии.
              </MessageBarBody>
              <MessageBarActions>
                <Button appearance="secondary" onClick={showToast}>Показать toast</Button>
              </MessageBarActions>
            </MessageBar>
          </div>

          <div className={styles.specimen}>
            <div className={styles.specimenHeading}>
              <h3>Состояния страницы</h3>
              <p>Переключите пример, чтобы увидеть один и тот же адаптер в разных состояниях.</p>
            </div>
            <TabList
              aria-label="Пример состояний страницы"
              selectedValue={previewState}
              onTabSelect={(_, data) => setPreviewState(data.value as PreviewState)}
            >
              <Tab value="loading">Загрузка</Tab>
              <Tab value="empty">Пусто</Tab>
              <Tab value="no-results">Нет результатов</Tab>
              <Tab value="error">Ошибка</Tab>
            </TabList>
            <div className={styles.pageStateCanvas}>
              <AppPageState
                kind={previewState}
                title={selectedStateCopy.title}
                description={selectedStateCopy.description}
                actionLabel={previewState === 'error' ? 'Вернуть пустое состояние' : undefined}
                onAction={previewState === 'error' ? () => setPreviewState('empty') : undefined}
              />
            </div>
          </div>

          <div className={styles.specimen}>
            <div className={styles.specimenHeading}>
              <h3>Вкладки</h3>
              <p>TabList подходит для переключения связанного содержимого в одном рабочем контексте.</p>
            </div>
            <TabList
              aria-label="Пример навигации по рабочему пространству"
              selectedValue={navigationTab}
              onTabSelect={(_, data) => setNavigationTab(data.value as string)}
            >
              <Tab value="overview">Обзор</Tab>
              <Tab value="checks">Проверки</Tab>
              <Tab value="history">История</Tab>
            </TabList>
            <div className={styles.navigationPreview} role="status">
              <Text weight="semibold">
                {navigationTab === 'overview'
                  ? 'Сводка рабочего пространства'
                  : navigationTab === 'checks'
                    ? 'Список проверок'
                    : 'История изменений'}
              </Text>
              <Text size={300}>Содержимое меняется без ухода со страницы.</Text>
            </div>
          </div>
        </section>

        <section className={styles.section} id="data">
          <div className={styles.sectionIntro}>
            <div>
              <h2>Данные и фильтры</h2>
              <p>Общие адаптеры объединяют фильтрацию, таблицы, responsive-поведение и открытие деталей.</p>
            </div>
            <code className={styles.sourcePath}>AppFilterBar · AppDataGrid</code>
          </div>

          <AppFilterBar
            className={styles.catalogFilters}
            label="Фильтры каталога компонентов"
            resultCount={filteredCatalogItems.length}
            resultLabel="компонентов"
            appliedFilters={catalogQuery || catalogLayer !== 'all' ? (
              <AppStatusBadge tone="informative">Есть активные фильтры</AppStatusBadge>
            ) : undefined}
            actions={(
              <Button appearance="subtle" icon={<ArrowClockwise20Regular />} onClick={resetCatalogFilters}>
                Сбросить
              </Button>
            )}
          >
            <AppFilterField label="Поиск" description="Ищет по названию, назначению и пути исходника.">
              <SearchBox
                aria-label="Поиск компонента"
                contentBefore={<Search20Regular />}
                placeholder="Например, drawer"
                value={catalogQuery}
                onChange={(_, data) => setCatalogQuery(data.value)}
              />
            </AppFilterField>
            <AppFilterField label="Слой">
              <Select
                aria-label="Слой компонента"
                value={catalogLayer}
                onChange={(event) => setCatalogLayer(event.target.value)}
              >
                <option value="all">Все слои</option>
                <option value="Структура">Структура</option>
                <option value="Фильтрация">Фильтрация</option>
                <option value="Данные">Данные</option>
                <option value="Обратная связь">Обратная связь</option>
                <option value="Оверлеи">Оверлеи</option>
                <option value="Поля">Поля</option>
                <option value="Legacy">Legacy</option>
              </Select>
            </AppFilterField>
          </AppFilterBar>

          <div className={styles.dataGridWrap}>
            <AppDataGrid
              ariaLabel="Каталог глобальных компонентов"
              columns={catalogColumns}
              items={filteredCatalogItems}
              getRowId={(item) => item.id}
              getRowLabel={(item) => item.name}
              onRowClick={handleCatalogItemClick}
              responsiveCards
              fillAvailableWidth
              emptyTitle="Компоненты не найдены"
              emptyDescription="Измените запрос или сбросьте фильтры."
              emptyAction={<Button appearance="secondary" onClick={resetCatalogFilters}>Сбросить фильтры</Button>}
            />
          </div>
          <p className={styles.tableHint}>Выберите строку, чтобы открыть тот же паттерн панели деталей, который используют рабочие экраны.</p>
        </section>

        <section className={styles.section} id="overlays">
          <div className={styles.sectionIntro}>
            <div>
              <h2>Оверлеи</h2>
              <p>Диалог защищает фокус для подтверждения, а панель деталей сохраняет контекст списка.</p>
            </div>
            <code className={styles.sourcePath}>AppDialog · AppDetailsDrawer</code>
          </div>
          <div className={styles.overlayActions}>
            <Button appearance="primary" icon={<Open20Regular />} onClick={() => setIsDialogOpen(true)}>
              Открыть диалог
            </Button>
            <Button
              appearance="secondary"
              icon={<Open20Regular />}
              onClick={() => {
                setSelectedComponent(catalogItems[0]);
                setIsDrawerOpen(true);
              }}
            >
              Открыть панель
            </Button>
          </div>
        </section>

        <section className={styles.section} id="migration">
          <div className={styles.sectionIntro}>
            <div>
              <h2>Legacy / migration</h2>
              <p>Эти компоненты ещё используются. Новые рабочие поверхности следует собирать из Fluent-примитивов и App-адаптеров.</p>
            </div>
            <AppStatusBadge tone="neutral">Поддерживается</AppStatusBadge>
          </div>

          <LegacyComponentsGallery />
        </section>
          </div>
        </div>
      </div>
      </SidebarLayoutShell>

      <AppDialog
        open={isDialogOpen}
        onOpenChange={setIsDialogOpen}
        title="Подтверждение действия"
        actions={(
          <>
            <Button appearance="secondary" onClick={() => setIsDialogOpen(false)}>Отмена</Button>
            <Button
              appearance="primary"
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
        <Text>Диалог подходит для действий, которые требуют явного решения и защищённого фокуса.</Text>
      </AppDialog>

      <AppDetailsDrawer
        ariaLabel={'Компонент: ' + selectedComponent.name}
        open={isDrawerOpen}
        onOpenChange={setIsDrawerOpen}
        title={'Компонент: ' + selectedComponent.name}
        modalType="non-modal"
        variant="peek"
        actions={<Button appearance="primary" onClick={() => setIsDrawerOpen(false)}>Закрыть</Button>}
      >
        <div className={styles.drawerContent}>
          <AppStatusBadge tone={selectedComponent.tone}>{selectedComponent.status}</AppStatusBadge>
          <Text size={400} weight="semibold">{selectedComponent.purpose}</Text>
          <dl className={styles.drawerFacts}>
            <div>
              <dt>Слой</dt>
              <dd>{selectedComponent.layer}</dd>
            </div>
            <div>
              <dt>Источник</dt>
              <dd><code className={styles.sourcePath}>{selectedComponent.source}</code></dd>
            </div>
          </dl>
          <Text size={300}>
            Используйте эту панель для контекста выбранной строки, не теряя результаты поиска и фильтры в фоне.
          </Text>
        </div>
      </AppDetailsDrawer>
    </div>
  );
};

export default DesignSystemPage;
