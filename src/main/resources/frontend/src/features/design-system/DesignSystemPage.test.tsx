import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { FluentProvider, webLightTheme } from '@fluentui/react-components';
import { describe, expect, it } from 'vitest';
import { AppToastProvider } from '../../components/fluent';
import { DesignSystemPage } from './DesignSystemPage';

const renderPage = () => render(
  <FluentProvider theme={webLightTheme}>
    <AppToastProvider>
      <DesignSystemPage />
    </AppToastProvider>
  </FluentProvider>,
);

describe('DesignSystemPage', () => {
  it('renders the recommended and legacy component catalog', () => {
    renderPage();

    expect(screen.getByRole('heading', { level: 1, name: 'Дизайн-система' })).toBeTruthy();
    expect(screen.getByText('Fluent — стандарт для новых экранов')).toBeTruthy();
    const contents = screen.getByRole('navigation', { name: 'Оглавление дизайн-системы' });
    expect(within(contents).getByRole('button', { name: 'Таблицы и фильтры' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 2, name: 'Сравнение Fluent и legacy' })).toBeTruthy();
    expect(screen.getByRole('region', { name: 'Сравнение Fluent и legacy-компонентов' })).toBeTruthy();
    expect(screen.getByText('Рекомендуемый слой для новых экранов')).toBeTruthy();
    expect(screen.getByText('Поддерживаемый слой совместимости')).toBeTruthy();
    expect(screen.getByRole('grid', { name: 'Каталог глобальных компонентов' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 2, name: 'Legacy / migration' })).toBeTruthy();
    expect(screen.getAllByText('AppPageHeader').length).toBeGreaterThan(0);
    expect(screen.getByRole('heading', { level: 3, name: 'Элементы и формы' })).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Legacy таблица компонентов' })).toBeTruthy();
    expect(screen.getByText('ConfirmationDialogHost')).toBeTruthy();
    expect(screen.getByRole('heading', { level: 3, name: 'Фильтры и таблицы: один сценарий, два контракта' })).toBeTruthy();
    expect(screen.getByRole('grid', { name: 'Fluent: таблица сравнения' })).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Legacy: таблица сравнения' })).toBeTruthy();
    const legacyTablePanel = screen.getByRole('heading', {
      level: 4,
      name: 'DataTableToolbar + DataTable',
    }).closest('section');
    expect(legacyTablePanel).toBeTruthy();
    expect(within(legacyTablePanel!).getByRole('button', {
      name: /Показано \d+-\d+ из \d+/,
    })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 3, name: 'Карта соответствий всех глобальных компонентов' })).toBeTruthy();
  });

  it('marks the selected table of contents item as the current location', async () => {
    const user = userEvent.setup();
    renderPage();

    const contents = screen.getByRole('navigation', { name: 'Оглавление дизайн-системы' });
    const migrationItem = within(contents).getByRole('button', { name: 'Legacy / migration' });
    await user.click(migrationItem);

    expect(migrationItem.getAttribute('aria-current')).toBe('page');
  });

  it('filters the page-like contents list without changing the catalog', async () => {
    const user = userEvent.setup();
    renderPage();

    const contents = screen.getByRole('navigation', { name: 'Оглавление дизайн-системы' });
    await user.type(screen.getByRole('textbox', { name: 'Поиск по оглавлению' }), 'таблицы');

    expect(within(contents).getByRole('button', { name: 'Таблицы и фильтры' })).toBeTruthy();
    expect(within(contents).queryByRole('button', { name: 'Основы' })).toBeNull();
    expect(screen.getByRole('heading', { level: 2, name: 'Основы' })).toBeTruthy();
  });

  it('opens a live legacy modal specimen', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Modal' }));
    expect(screen.getByRole('dialog', { name: 'Legacy Modal' })).toBeTruthy();
  });

  it('keeps the side-by-side comparison controls independent', async () => {
    const user = userEvent.setup();
    renderPage();

    const fluentSearchCard = screen.getByRole('article', { name: 'Fluent: SearchBox + AppStatusBadge' });
    const legacySearchCard = screen.getByRole('article', { name: 'Legacy: SearchInput + Badge' });
    await user.type(within(fluentSearchCard).getByRole('searchbox', { name: 'Fluent: поиск компонентов' }), 'drawer');

    expect(within(fluentSearchCard).getByText('Поиск: drawer')).toBeTruthy();
    expect(within(legacySearchCard).getByText('Без фильтра')).toBeTruthy();

    const fluentNavigationCard = screen.getByRole('article', { name: 'Fluent: AppStatusBadge + TabList' });
    const legacyNavigationCard = screen.getByRole('article', { name: 'Legacy: Badge + Tabs' });
    await user.click(within(fluentNavigationCard).getByRole('tab', { name: 'Проверки' }));

    expect(within(fluentNavigationCard).getByRole('tab', { name: 'Проверки' }).getAttribute('aria-selected')).toBe('true');
    expect(within(legacyNavigationCard).getByRole('tab', { name: 'Обзор' }).getAttribute('aria-selected')).toBe('true');
    expect(within(legacyNavigationCard).getByRole('tablist', { name: 'Legacy: навигация сравнения' })).toBeTruthy();
  });

  it('keeps the table-to-table filters independent', async () => {
    const user = userEvent.setup();
    renderPage();

    const fluentTable = screen.getByRole('grid', { name: 'Fluent: таблица сравнения' });
    const legacyTable = screen.getByRole('table', { name: 'Legacy: таблица сравнения' });
    await user.type(screen.getByRole('searchbox', { name: 'Fluent: поиск в таблице сравнения' }), 'токены');

    expect(within(fluentTable).getByText('Семантические токены')).toBeTruthy();
    expect(within(legacyTable).getByText('Каталог компонентов')).toBeTruthy();
  });

  it('opens the Fluent overlay specimen in the comparison board', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Открыть Fluent dialog' }));
    expect(screen.getByRole('dialog', { name: 'Fluent: подтверждение сравнения' })).toBeTruthy();
  });

  it('opens the legacy overlay specimen in the comparison board', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Открыть legacy Modal' }));
    expect(screen.getByRole('dialog', { name: 'Legacy: подтверждение сравнения' })).toBeTruthy();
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
    expect(screen.getByRole('dialog', { name: 'Компонент: AppPageHeader' })).toBeTruthy();
  });
});
