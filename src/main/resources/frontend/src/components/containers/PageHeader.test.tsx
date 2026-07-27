import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Heading } from '../elements';
import { PageHeader } from './PageHeader';
import { SectionHeader } from './SectionHeader';

describe('global page-header contract', () => {
  it('marks the shared PageHeader and its semantic slots', () => {
    render(
      <PageHeader
        title={<Heading level={2} size="large">Общий заголовок</Heading>}
        subtitle="Сводные данные"
        actions={<button type="button">Создать</button>}
      />,
    );

    const header = screen.getByRole('banner');
    const heading = screen.getByRole('heading', { level: 2, name: 'Общий заголовок' });

    expect(header.getAttribute('data-app-page-header')).toBe('true');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(heading.closest('[data-app-page-header-title="true"]')).toBeTruthy();
    expect(screen.getByText('Сводные данные').getAttribute('data-app-page-header-meta')).toBe('true');
    expect(screen.getByRole('button', { name: 'Создать' }).closest('[data-app-page-header-actions="true"]')).toBeTruthy();
  });

  it('opts SectionHeader into the contract only in page-header mode', () => {
    const { rerender } = render(
      <SectionHeader
        isPageHeader
        title={<Heading level={2} size="large">Заголовок страницы</Heading>}
        subtitle="Контекст страницы"
        actions={<button type="button">Действие</button>}
      />,
    );
    const pageHeader = screen.getByText('Заголовок страницы').closest('[data-app-page-header]');

    expect(pageHeader?.getAttribute('data-app-page-header')).toBe('true');
    expect(pageHeader?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(pageHeader?.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(screen.getByRole('heading', { level: 2 }).closest('[data-app-page-header-title="true"]')).toBeTruthy();
    expect(screen.getByText('Контекст страницы').getAttribute('data-app-page-header-meta')).toBe('true');
    expect(screen.getByRole('button', { name: 'Действие' }).closest('[data-app-page-header-actions="true"]')).toBeTruthy();

    rerender(<SectionHeader title="Заголовок секции" />);

    expect(screen.getByText('Заголовок секции').closest('[data-app-page-header]')).toBeNull();
  });
});
