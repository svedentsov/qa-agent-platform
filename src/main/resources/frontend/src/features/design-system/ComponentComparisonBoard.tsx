import { useState, type ReactNode } from 'react';
import {
  Accordion,
  AccordionHeader,
  AccordionItem,
  AccordionPanel,
  Button,
  Checkbox,
  Field,
  Input,
  Menu,
  MenuItem,
  MenuList,
  MenuPopover,
  MenuTrigger,
  SearchBox,
  Tab,
  TabList,
  ToggleButton,
} from '@fluentui/react-components';
import { Add20Regular, Open20Regular, Search20Regular } from '@fluentui/react-icons';
import { AppDialog, AppStatusBadge } from '../../components/fluent';
import {
  Badge as LegacyBadge,
  Button as LegacyButton,
  Checkbox as LegacyCheckbox,
  Input as LegacyInput,
} from '../../components/elements';
import { FormField } from '../../components/FormFields';
import { SearchInput as LegacySearchInput } from '../../components/SearchInput';
import { Tabs } from '../../components/Tabs';
import { ToggleGroup } from '../../components/toggle-group';
import { CollapsibleSection } from '../../components/containers';
import { Modal as LegacyModal } from '../../components/Modal';
import { DropdownMenu } from '../../components/menu';
import styles from './ComponentComparisonBoard.module.css';

type ComparisonRowProps = {
  title: string;
  description: string;
  children: ReactNode;
};

type ComparisonCardProps = {
  layer: 'fluent' | 'legacy';
  title: string;
  source: string;
  description: string;
  children: ReactNode;
};

const comparisonTabs = [
  { id: 'overview', label: 'Обзор' },
  { id: 'checks', label: 'Проверки' },
  { id: 'history', label: 'История' },
];

const ComparisonRow = ({ title, description, children }: ComparisonRowProps) => (
  <section className={styles.comparisonRow}>
    <div className={styles.rowIntro}>
      <h3>{title}</h3>
      <p>{description}</p>
    </div>
    {children}
  </section>
);

const ComparisonCard = ({ layer, title, source, description, children }: ComparisonCardProps) => {
  const isFluent = layer === 'fluent';

  return (
    <article
      className={styles.comparisonCard}
      data-layer={layer}
      aria-label={`${isFluent ? 'Fluent' : 'Legacy'}: ${title}`}
    >
      <header className={styles.cardHeader}>
        <div>
          <h4>{title}</h4>
          <p>{description}</p>
        </div>
        <span className={styles.layerTag}>{isFluent ? 'Рекомендуется' : 'Поддерживается'}</span>
      </header>
      <code className={styles.sourcePath}>{source}</code>
      <div className={styles.samples}>{children}</div>
    </article>
  );
};

export const ComponentComparisonBoard = () => {
  const [fluentSearch, setFluentSearch] = useState('');
  const [legacySearch, setLegacySearch] = useState('');
  const [fluentTab, setFluentTab] = useState('overview');
  const [legacyTab, setLegacyTab] = useState('overview');
  const [fluentView, setFluentView] = useState<'list' | 'grid'>('list');
  const [legacyView, setLegacyView] = useState('list');
  const [isLegacyDisclosureOpen, setIsLegacyDisclosureOpen] = useState(true);
  const [activeOverlay, setActiveOverlay] = useState<'fluent' | 'legacy' | null>(null);
  const [menuFeedback, setMenuFeedback] = useState('');

  return (
    <section className={styles.board} aria-label="Сравнение Fluent и legacy-компонентов">
      <div className={styles.columnHeaders} aria-hidden="true">
        <div data-layer="fluent">
          <span>Fluent</span>
          <strong>Рекомендуемый слой для новых экранов</strong>
        </div>
        <div data-layer="legacy">
          <span>Legacy</span>
          <strong>Поддерживаемый слой совместимости</strong>
        </div>
      </div>

      <ComparisonRow
        title="Действия и поля"
        description="Одинаковая задача показана рядом: действие, обязательное поле и переключатель состояния."
      >
        <ComparisonCard
          layer="fluent"
          title="Fluent primitives"
          source="@fluentui/react-components"
          description="Стандартный контракт для новых рабочих поверхностей."
        >
          <div className={styles.actionRow}>
            <Button appearance="primary" icon={<Add20Regular />}>Создать</Button>
            <Button appearance="secondary">Сохранить</Button>
          </div>
          <Field label="Название агента" required>
            <Input aria-label="Fluent: название агента" defaultValue="Анализатор регрессий" />
          </Field>
          <Checkbox label="Агент активен" defaultChecked />
        </ComparisonCard>

        <ComparisonCard
          layer="legacy"
          title="elements + FormField"
          source="components/elements · FormFields"
          description="Совместимый API прежнего UI-слоя."
        >
          <div className={styles.actionRow}>
            <LegacyButton>Создать</LegacyButton>
            <LegacyButton variant="secondary">Сохранить</LegacyButton>
          </div>
          <FormField label="Название агента" required>
            <LegacyInput aria-label="Legacy: название агента" defaultValue="Анализатор регрессий" />
          </FormField>
          <LegacyCheckbox defaultChecked>Агент активен</LegacyCheckbox>
        </ComparisonCard>
      </ComparisonRow>

      <ComparisonRow
        title="Статус и навигация"
        description="Сравните семантический статус и переключение связанного рабочего контекста."
      >
        <ComparisonCard
          layer="fluent"
          title="AppStatusBadge + TabList"
          source="components/fluent · @fluentui/react-components"
          description="Единые статусы и доступная навигация в новом слое."
        >
          <AppStatusBadge tone="success">Готово</AppStatusBadge>
          <TabList
            aria-label="Fluent: навигация сравнения"
            selectedValue={fluentTab}
            onTabSelect={(_, data) => setFluentTab(data.value as string)}
          >
            {comparisonTabs.map((tab) => <Tab key={tab.id} value={tab.id}>{tab.label}</Tab>)}
          </TabList>
          <div className={styles.toggleRow} aria-label="Fluent: переключатель представления">
            <ToggleButton checked={fluentView === 'list'} onClick={() => setFluentView('list')}>Список</ToggleButton>
            <ToggleButton checked={fluentView === 'grid'} onClick={() => setFluentView('grid')}>Сетка</ToggleButton>
          </div>
          <output className={styles.selectionOutput}>Выбран Fluent-раздел: {comparisonTabs.find((tab) => tab.id === fluentTab)?.label}</output>
          <p className={styles.patternNote}>
            <code>NavDrawer / Nav / Tree</code> собираются из Fluent-примитивов: отдельного <code>AppNavigationSidebar</code> пока нет.
          </p>
        </ComparisonCard>

        <ComparisonCard
          layer="legacy"
          title="Badge + Tabs"
          source="components/elements · Tabs"
          description="Предыдущий набор, остающийся доступным существующим экранам."
        >
          <LegacyBadge variant="success">Готово</LegacyBadge>
          <Tabs
            ariaLabel="Legacy: навигация сравнения"
            tabs={comparisonTabs}
            activeTab={legacyTab}
            onChange={setLegacyTab}
          />
          <ToggleGroup
            ariaLabel="Legacy: переключатель представления"
            options={[
              { id: 'list', label: 'Список' },
              { id: 'grid', label: 'Сетка' },
            ]}
            activeOption={legacyView}
            onChange={setLegacyView}
            persistState={false}
            variant="pills"
          />
          <output className={styles.selectionOutput}>Выбран legacy-раздел: {comparisonTabs.find((tab) => tab.id === legacyTab)?.label}</output>
          <p className={styles.patternNote}>
            <code>FilterSidebar</code>, <code>ProjectSidebar</code>, <code>NavigationList</code> и <code>TableOfContents</code> остаются
            живыми legacy-организмами в полном каталоге ниже.
          </p>
        </ComparisonCard>
      </ComparisonRow>

      <ComparisonRow
        title="Структура страницы и раскрываемые блоки"
        description="У AppPageHeader есть прямая пара PageHeader, а CollapsibleSection переходит на Fluent Accordion."
      >
        <ComparisonCard
          layer="fluent"
          title="AppPageHeader + Accordion"
          source="components/fluent/AppPageHeader · @fluentui/react-components"
          description="Page header показан выше как реальная шапка страницы; здесь — безопасный вложенный паттерн раскрытия."
        >
          <div className={styles.headerMap}>
            <div>
              <strong>AppPageHeader</strong>
              <span>title + description + actions</span>
            </div>
            <AppStatusBadge tone="brand">Реальный пример выше</AppStatusBadge>
          </div>
          <Accordion collapsible defaultOpenItems={['comparison-disclosure']}>
            <AccordionItem value="comparison-disclosure">
              <AccordionHeader>Дополнительные параметры</AccordionHeader>
              <AccordionPanel>Accordion хранит доступную кнопку, состояние и область раскрытия в одном контракте.</AccordionPanel>
            </AccordionItem>
          </Accordion>
        </ComparisonCard>

        <ComparisonCard
          layer="legacy"
          title="PageHeader + CollapsibleSection"
          source="components/containers/PageHeader · CollapsibleSection"
          description="PageHeader и его живой specimen доступны в legacy-каталоге; ниже показан controlled legacy-collapse."
        >
          <div className={styles.headerMap}>
            <div>
              <strong>PageHeader</strong>
              <span>title + subtitle + actions + tabs</span>
            </div>
            <LegacyBadge variant="neutral">Поддерживается</LegacyBadge>
          </div>
          <CollapsibleSection
            title="Дополнительные параметры"
            isOpen={isLegacyDisclosureOpen}
            onToggle={() => setIsLegacyDisclosureOpen((current) => !current)}
          >
            <p className={styles.collapseCopy}>Состояние раскрытия управляется снаружи через isOpen / onToggle.</p>
          </CollapsibleSection>
        </ComparisonCard>
      </ComparisonRow>

      <ComparisonRow
        title="Поиск и отбор"
        description="Оба слоя решают один сценарий: найти компонент по имени и увидеть применённый контекст."
      >
        <ComparisonCard
          layer="fluent"
          title="SearchBox + AppStatusBadge"
          source="@fluentui/react-components · components/fluent"
          description="Новый паттерн поиска с семантической индикацией."
        >
          <SearchBox
            aria-label="Fluent: поиск компонентов"
            contentBefore={<Search20Regular />}
            placeholder="Найти компонент"
            value={fluentSearch}
            onChange={(_, data) => setFluentSearch(data.value)}
          />
          <AppStatusBadge tone={fluentSearch ? 'informative' : 'neutral'}>
            {fluentSearch ? `Поиск: ${fluentSearch}` : 'Без фильтра'}
          </AppStatusBadge>
        </ComparisonCard>

        <ComparisonCard
          layer="legacy"
          title="SearchInput + Badge"
          source="components/SearchInput · elements"
          description="Совместимый поисковый контрол прежнего слоя."
        >
          <LegacySearchInput
            aria-label="Legacy: поиск компонентов"
            placeholder="Найти компонент"
            value={legacySearch}
            onChange={setLegacySearch}
          />
          <LegacyBadge variant={legacySearch ? 'primary' : 'neutral'}>
            {legacySearch ? `Поиск: ${legacySearch}` : 'Без фильтра'}
          </LegacyBadge>
        </ComparisonCard>
      </ComparisonRow>

      <ComparisonRow
        title="Меню и модальные действия"
        description="Оба слоя умеют открыть меню и защитить фокус в диалоге, но новый слой использует декларативные Fluent-примитивы."
      >
        <ComparisonCard
          layer="fluent"
          title="Menu + AppDialog"
          source="@fluentui/react-components · components/fluent/AppDialog"
          description="Меню и диалог состоят из Fluent primitives; AppDialog задаёт общий контракт продукта."
        >
          <div className={styles.overlayActionRow}>
            <Menu>
              <MenuTrigger disableButtonEnhancement>
                <Button appearance="secondary" aria-label="Fluent: меню сравнения">Действия</Button>
              </MenuTrigger>
              <MenuPopover>
                <MenuList>
                  <MenuItem onClick={() => setMenuFeedback('Fluent: выбрано «Открыть».')}>Открыть</MenuItem>
                  <MenuItem onClick={() => setMenuFeedback('Fluent: выбрано «Архивировать».')}>Архивировать</MenuItem>
                </MenuList>
              </MenuPopover>
            </Menu>
            <Button appearance="primary" icon={<Open20Regular />} onClick={() => setActiveOverlay('fluent')}>
              Открыть Fluent dialog
            </Button>
          </div>
          {menuFeedback && <output className={styles.selectionOutput}>{menuFeedback}</output>}
        </ComparisonCard>

        <ComparisonCard
          layer="legacy"
          title="DropdownMenu + Modal"
          source="components/menu · components/Modal"
          description="Совместимый menu API и legacy-modal остаются доступны существующим рабочим экранам."
        >
          <div className={styles.overlayActionRow}>
            <DropdownMenu
              triggerLabel="Действия"
              triggerAriaLabel="Legacy: меню сравнения"
              items={[
                { key: 'open', label: 'Открыть', onClick: () => setMenuFeedback('Legacy: выбрано «Открыть».') },
                { key: 'archive', label: 'Архивировать', onClick: () => setMenuFeedback('Legacy: выбрано «Архивировать».') },
              ]}
            />
            <LegacyButton onClick={() => setActiveOverlay('legacy')}>Открыть legacy Modal</LegacyButton>
          </div>
          {menuFeedback && <output className={styles.selectionOutput}>{menuFeedback}</output>}
        </ComparisonCard>
      </ComparisonRow>

      <AppDialog
        open={activeOverlay === 'fluent'}
        onOpenChange={(open) => setActiveOverlay(open ? 'fluent' : null)}
        title="Fluent: подтверждение сравнения"
        actions={<Button appearance="primary" onClick={() => setActiveOverlay(null)}>Готово</Button>}
      >
        Это живой AppDialog: состояние открытости передаётся через open / onOpenChange.
      </AppDialog>
      <LegacyModal
        isOpen={activeOverlay === 'legacy'}
        onClose={() => setActiveOverlay(null)}
        title="Legacy: подтверждение сравнения"
        footer={<LegacyButton onClick={() => setActiveOverlay(null)}>Закрыть</LegacyButton>}
      >
        Это живой legacy Modal: закрытие управляется через isOpen / onClose.
      </LegacyModal>
    </section>
  );
};
