import { useState, type ReactNode } from 'react';
import { ExternalLink, Plus } from 'lucide-react';
import { Badge, Button, Checkbox, Input } from '../../components/elements';
import { Field } from '../../components/FormFields';
import { SearchInput } from '../../components/SearchInput';
import { Tabs } from '../../components/Tabs';
import { ToggleGroup } from '../../components/toggle-group';
import { CollapsibleSection } from '../../components/containers';
import { Modal } from '../../components/Modal';
import { DropdownMenu } from '../../components/menu';
import { Tooltip } from '../../components/Tooltip';
import styles from './ComponentComparisonBoard.module.css';

type SpecimenRowProps = {
  title: string;
  description: string;
  children: ReactNode;
};

type SpecimenCardProps = {
  contract: 'base' | 'composed';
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

const SpecimenRow = ({ title, description, children }: SpecimenRowProps) => (
  <section className={styles.comparisonRow}>
    <div className={styles.rowIntro}>
      <h3>{title}</h3>
      <p>{description}</p>
    </div>
    {children}
  </section>
);

const SpecimenCard = ({ contract, title, source, description, children }: SpecimenCardProps) => (
  <article
    className={styles.comparisonCard}
    data-contract={contract}
    aria-label={`${contract === 'base' ? 'Базовый' : 'Составной'} контракт: ${title}`}
  >
    <header className={styles.cardHeader}>
      <div>
        <h4>{title}</h4>
        <p>{description}</p>
      </div>
      <span className={styles.layerTag}>{contract === 'base' ? 'Базовый' : 'Составной'}</span>
    </header>
    <code className={styles.sourcePath}>{source}</code>
    <div className={styles.samples}>{children}</div>
  </article>
);

/** Live specimens for the canonical global UI layer. */
export const ComponentComparisonBoard = () => {
  const [baseSearch, setBaseSearch] = useState('');
  const [composedSearch, setComposedSearch] = useState('');
  const [baseTab, setBaseTab] = useState('overview');
  const [composedTab, setComposedTab] = useState('overview');
  const [baseView, setBaseView] = useState('list');
  const [composedView, setComposedView] = useState('list');
  const [isDisclosureOpen, setIsDisclosureOpen] = useState(true);
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [menuFeedback, setMenuFeedback] = useState('');

  return (
    <section className={styles.board} aria-label="Каталог базовых и составных компонентов">
      <div className={styles.columnHeaders} aria-hidden="true">
        <div data-contract="base">
          <span>Базовый контракт</span>
          <strong>Самостоятельные элементы управления</strong>
        </div>
        <div data-contract="composed">
          <span>Составной контракт</span>
          <strong>Проверенные продуктовые комбинации</strong>
        </div>
      </div>

      <SpecimenRow
        title="Действия и поля"
        description="Кнопки, обязательное поле и переключатель используют нативную семантику и общий focus ring."
      >
        <SpecimenCard
          contract="base"
          title="Button + Input + Checkbox"
          source="components/elements"
          description="Минимальные строительные блоки для компактных форм."
        >
          <div className={styles.actionRow}>
            <Button variant="primary" icon={<Plus size={16} aria-hidden="true" />}>Создать</Button>
            <Button variant="secondary">Сохранить</Button>
          </div>
          <Input aria-label="Базовый контракт: название агента" defaultValue="Анализатор регрессий" />
          <Checkbox defaultChecked>Агент активен</Checkbox>
        </SpecimenCard>

        <SpecimenCard
          contract="composed"
          title="Field + elements"
          source="components/FormFields · components/elements"
          description="Field связывает подпись, обязательность, подсказку и ошибку с контролом."
        >
          <div className={styles.actionRow}>
            <Button variant="primary">Создать</Button>
            <Tooltip content="Черновик можно продолжить позже" inline>
              <Button variant="outline">Сохранить черновик</Button>
            </Tooltip>
          </div>
          <Field label="Название агента" required hint="Название отображается в каталоге.">
            <Input aria-label="Составной контракт: название агента" defaultValue="Анализатор регрессий" />
          </Field>
          <Checkbox defaultChecked description="Состояние можно изменить после создания.">Агент активен</Checkbox>
        </SpecimenCard>
      </SpecimenRow>

      <SpecimenRow
        title="Статус и навигация"
        description="Два независимых controlled-примера показывают вкладки и переключение представления."
      >
        <SpecimenCard
          contract="base"
          title="Badge + Tabs"
          source="components/elements · components/Tabs"
          description="Статус и секционная навигация без дополнительной оболочки."
        >
          <Badge variant="success">Готово</Badge>
          <Tabs
            ariaLabel="Базовый контракт: навигация"
            tabs={comparisonTabs}
            activeTab={baseTab}
            onChange={setBaseTab}
          />
          <ToggleGroup
            ariaLabel="Базовый контракт: переключатель представления"
            options={[{ id: 'list', label: 'Список' }, { id: 'grid', label: 'Сетка' }]}
            activeOption={baseView}
            onChange={setBaseView}
            persistState={false}
            variant="pills"
          />
          <output className={styles.selectionOutput}>
            Выбран раздел: {comparisonTabs.find((tab) => tab.id === baseTab)?.label}
          </output>
        </SpecimenCard>

        <SpecimenCard
          contract="composed"
          title="Tabs + ToggleGroup"
          source="components/Tabs · components/toggle-group"
          description="Композиция для рабочего пространства с режимами списка и сетки."
        >
          <Badge variant="info">3 проверки</Badge>
          <Tabs
            ariaLabel="Составной контракт: навигация"
            tabs={comparisonTabs}
            activeTab={composedTab}
            onChange={setComposedTab}
          />
          <ToggleGroup
            ariaLabel="Составной контракт: переключатель представления"
            options={[{ id: 'list', label: 'Список' }, { id: 'grid', label: 'Сетка' }]}
            activeOption={composedView}
            onChange={setComposedView}
            persistState={false}
            variant="pills"
          />
          <output className={styles.selectionOutput}>
            Выбран раздел: {comparisonTabs.find((tab) => tab.id === composedTab)?.label}
          </output>
        </SpecimenCard>
      </SpecimenRow>

      <SpecimenRow
        title="Структура и раскрытие"
        description="Контейнеры задают иерархию, а CollapsibleSection сохраняет controlled-модель состояния."
      >
        <SpecimenCard
          contract="base"
          title="PageHeader contract"
          source="components/containers/PageHeader"
          description="Заголовок страницы предоставляет title, subtitle и слот действий."
        >
          <div className={styles.headerMap}>
            <div>
              <strong>PageHeader</strong>
              <span>title + subtitle + actions + tabs</span>
            </div>
            <Badge variant="success">Канонический</Badge>
          </div>
          <p className={styles.patternNote}>Живой заголовок используется в оболочке этой страницы.</p>
        </SpecimenCard>

        <SpecimenCard
          contract="composed"
          title="CollapsibleSection"
          source="components/containers/CollapsibleSection"
          description="Кнопка, состояние и область раскрытия связаны доступным контрактом."
        >
          <CollapsibleSection
            title="Дополнительные параметры"
            isOpen={isDisclosureOpen}
            onToggle={() => setIsDisclosureOpen((current) => !current)}
          >
            <p className={styles.collapseCopy}>Состояние раскрытия управляется через isOpen / onToggle.</p>
          </CollapsibleSection>
        </SpecimenCard>
      </SpecimenRow>

      <SpecimenRow
        title="Поиск и отбор"
        description="Оба экземпляра независимы: изменение одного не затрагивает соседний контекст."
      >
        <SpecimenCard
          contract="base"
          title="SearchInput"
          source="components/SearchInput"
          description="Поисковый контрол с очисткой по Escape и возвратом фокуса."
        >
          <SearchInput
            aria-label="Базовый контракт: поиск компонентов"
            placeholder="Найти компонент"
            value={baseSearch}
            onChange={setBaseSearch}
          />
          <Badge variant={baseSearch ? 'primary' : 'neutral'}>
            {baseSearch ? `Поиск: ${baseSearch}` : 'Без фильтра'}
          </Badge>
        </SpecimenCard>

        <SpecimenCard
          contract="composed"
          title="SearchInput + Badge"
          source="components/SearchInput · components/elements"
          description="Поиск вместе с видимой индикацией активного фильтра."
        >
          <SearchInput
            aria-label="Составной контракт: поиск компонентов"
            placeholder="Найти компонент"
            value={composedSearch}
            onChange={setComposedSearch}
          />
          <Badge variant={composedSearch ? 'info' : 'neutral'}>
            {composedSearch ? `Поиск: ${composedSearch}` : 'Без фильтра'}
          </Badge>
        </SpecimenCard>
      </SpecimenRow>

      <SpecimenRow
        title="Меню и модальные действия"
        description="Меню и Modal используют общий portal-root, возврат фокуса и закрытие по Escape."
      >
        <SpecimenCard
          contract="base"
          title="DropdownMenu"
          source="components/menu"
          description="Готовый список действий с клавиатурной навигацией."
        >
          <DropdownMenu
            triggerLabel="Действия"
            triggerAriaLabel="Меню примера"
            items={[
              { key: 'open', label: 'Открыть', onClick: () => setMenuFeedback('Выбрано «Открыть».') },
              { key: 'archive', label: 'Архивировать', onClick: () => setMenuFeedback('Выбрано «Архивировать».') },
            ]}
          />
          {menuFeedback && <output className={styles.selectionOutput}>{menuFeedback}</output>}
        </SpecimenCard>

        <SpecimenCard
          contract="composed"
          title="Button + Modal"
          source="components/elements · components/Modal"
          description="Декларативный диалог для явного решения пользователя."
        >
          <Button
            variant="primary"
            icon={<ExternalLink size={16} aria-hidden="true" />}
            onClick={() => setIsModalOpen(true)}
          >
            Открыть Modal
          </Button>
        </SpecimenCard>
      </SpecimenRow>

      <Modal
        isOpen={isModalOpen}
        onClose={() => setIsModalOpen(false)}
        title="Подтверждение примера"
        footer={<Button variant="primary" onClick={() => setIsModalOpen(false)}>Готово</Button>}
      >
        Это живой Modal: открытость передаётся через isOpen, закрытие — через onClose.
      </Modal>
    </section>
  );
};
