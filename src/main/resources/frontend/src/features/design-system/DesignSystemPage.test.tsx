import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { DesignSystemPage } from './DesignSystemPage';

const renderPage = () => render(<DesignSystemPage />);

describe('DesignSystemPage', () => {
  it('renders the canonical global component catalog', () => {
    renderPage();

    expect(screen.getByRole('heading', { level: 1, name: 'Дизайн-система' })).toBeTruthy();
    expect(screen.getByText('Глобальный UI — стандарт проекта')).toBeTruthy();
    const contents = screen.getByRole('navigation', { name: 'Оглавление дизайн-системы' });
    expect(within(contents).getByRole('button', { name: 'Таблицы и фильтры' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 2, name: 'Компонентные контракты' })).toBeTruthy();
    expect(screen.getByRole('region', { name: 'Каталог базовых и составных компонентов' })).toBeTruthy();
    expect(screen.getByText('Самостоятельные элементы управления')).toBeTruthy();
    expect(screen.getByText('Проверенные продуктовые комбинации')).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Каталог глобальных компонентов' })).toBeTruthy();
    expect(screen.getByRole('navigation', { name: 'Глобальная навигация разделов' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Создать раздел' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 2, name: 'Полный каталог глобальных компонентов' })).toBeTruthy();
    expect(screen.getAllByText('PageHeader').length).toBeGreaterThan(0);
    expect(screen.getByRole('heading', { level: 3, name: 'Элементы и формы' })).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Таблица платформенных компонентов' })).toBeTruthy();
    expect(screen.getByText('ConfirmationDialogHost')).toBeTruthy();
    expect(screen.getByRole('img', { name: 'Новое сообщение' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 3, name: 'Таблицы и фильтры: два поддерживаемых сценария' })).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Компактная таблица каталога' })).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Расширенная таблица каталога' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 3, name: 'Карта контрактов всех глобальных компонентов' })).toBeTruthy();
  });

  it('marks the selected table of contents item as the current location', async () => {
    const user = userEvent.setup();
    renderPage();

    const contents = screen.getByRole('navigation', { name: 'Оглавление дизайн-системы' });
    const catalogItem = within(contents).getByRole('button', { name: 'Полный каталог' });
    await user.click(catalogItem);

    expect(catalogItem.getAttribute('aria-current')).toBe('page');
  });

  it('filters the page-like contents list without changing the catalog', async () => {
    const user = userEvent.setup();
    renderPage();

    const contents = screen.getByRole('navigation', { name: 'Оглавление дизайн-системы' });
    await user.type(screen.getByRole('searchbox', { name: 'Поиск по оглавлению' }), 'таблицы');

    expect(within(contents).getByRole('button', { name: 'Таблицы и фильтры' })).toBeTruthy();
    expect(within(contents).queryByRole('button', { name: 'Основы' })).toBeNull();
    expect(screen.getByRole('heading', { level: 2, name: 'Основы' })).toBeTruthy();
  });

  it('opens a live modal specimen from the full catalog', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Modal' }));
    expect(screen.getByRole('dialog', { name: 'Platform Modal' })).toBeTruthy();
  });

  it('keeps the side-by-side search specimens independent', async () => {
    const user = userEvent.setup();
    renderPage();

    const baseCard = screen.getByRole('article', { name: 'Базовый контракт: SearchInput' });
    const composedCard = screen.getByRole('article', { name: 'Составной контракт: SearchInput + Badge' });
    await user.type(within(baseCard).getByRole('searchbox', { name: 'Базовый контракт: поиск компонентов' }), 'drawer');

    expect(within(baseCard).getByText('Поиск: drawer')).toBeTruthy();
    expect(within(composedCard).getByText('Без фильтра')).toBeTruthy();
  });

  it('keeps the side-by-side navigation specimens independent', async () => {
    const user = userEvent.setup();
    renderPage();

    const baseCard = screen.getByRole('article', { name: 'Базовый контракт: Badge + Tabs' });
    const composedCard = screen.getByRole('article', { name: 'Составной контракт: Tabs + ToggleGroup' });
    await user.click(within(composedCard).getByRole('tab', { name: 'Проверки' }));

    expect(within(composedCard).getByRole('tab', { name: 'Проверки' }).getAttribute('aria-selected')).toBe('true');
    expect(within(baseCard).getByRole('tab', { name: 'Обзор' }).getAttribute('aria-selected')).toBe('true');
  });

  it('keeps the compact and advanced table filters independent', async () => {
    const user = userEvent.setup();
    renderPage();

    const compactTable = screen.getByRole('table', { name: 'Компактная таблица каталога' });
    const advancedTable = screen.getByRole('table', { name: 'Расширенная таблица каталога' });
    await user.type(screen.getByRole('searchbox', { name: 'Компактный сценарий: поиск в таблице' }), 'токены');

    expect(within(compactTable).getByText('Семантические токены')).toBeTruthy();
    expect(within(advancedTable).getByText('Каталог компонентов')).toBeTruthy();
  });

  it('demonstrates the shared compact navbar independently of the default navigation', async () => {
    const user = userEvent.setup();
    renderPage();

    const preview = screen.getByRole('region', { name: 'Пример компактного навбара' });
    const compactNav = within(preview).getByRole('navigation', { name: 'Компактная навигация правой панели' });
    expect(compactNav.closest('[data-section-navigation]')?.getAttribute('data-section-navigation-density'))
      .toBe('compact');
    expect(within(preview).getByRole('tabpanel', { name: 'Сводка' })).toBeTruthy();
    await user.click(within(preview).getByRole('tab', { name: 'Версии' }));
    expect(within(preview).getByRole('tabpanel', { name: 'Версии' }).textContent).toBe('История версий профиля');
    const defaultNav = screen.getByRole('navigation', { name: 'Глобальная навигация разделов' });
    expect(within(defaultNav).getByRole('tab', { name: 'Компоненты' }).getAttribute('aria-selected')).toBe('true');
    expect(defaultNav.closest('[data-section-navigation]')?.getAttribute('data-section-navigation-density'))
      .toBe('default');
  });

  it('opens the modal specimen in the component board', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Открыть Modal' }));
    expect(screen.getByRole('dialog', { name: 'Подтверждение примера' })).toBeTruthy();
  });

  it('switches the shared page-state preview and opens the confirmation dialog', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('tab', { name: 'Ошибка' }));
    expect(screen.getByText('Не удалось получить данные')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Открыть диалог' }));
    expect(screen.getByRole('dialog', { name: 'Подтверждение действия' })).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Отмена' }));
  });

  it('opens the details drawer from the shared overlay example', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Открыть панель' }));
    expect(screen.getByRole('dialog', { name: 'Компонент: PageHeader + SectionHeader' })).toBeTruthy();
  });

  it('filters the canonical catalog and opens row details', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.type(screen.getByRole('searchbox', { name: 'Поиск компонента' }), 'drawer');
    const catalog = screen.getByRole('table', { name: 'Каталог глобальных компонентов' });
    expect(within(catalog).getByText('Modal + DetailsDrawer')).toBeTruthy();
    expect(within(catalog).queryByText('DataTableToolbar + FilterControlsPanel')).toBeNull();

    await user.click(within(catalog).getByText('Modal + DetailsDrawer'));
    expect(screen.getByRole('dialog', { name: 'Компонент: Modal + DetailsDrawer' })).toBeTruthy();
  });
});
