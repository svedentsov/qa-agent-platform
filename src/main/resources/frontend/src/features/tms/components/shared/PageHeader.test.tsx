import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { PageHeader } from './PageHeader';

describe('TMS PageHeader', () => {
  it('exposes the compact global header slots', () => {
    render(
      <PageHeader
        title="Тест-кейсы"
        subtitle="Проект QA"
        actions={[{ label: 'Создать', icon: <span aria-hidden="true">+</span>, mobileIconOnly: true }]}
      />,
    );

    const heading = screen.getByRole('heading', { level: 1, name: 'Тест-кейсы' });
    const header = heading.closest('[data-app-page-header="true"]');

    expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header?.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(heading.getAttribute('data-app-page-header-title')).toBe('true');
    expect(screen.getByText('Проект QA').getAttribute('data-app-page-header-meta')).toBe('true');
    const action = screen.getByRole('button', { name: 'Создать' });
    expect(action.closest('[data-app-page-header-actions="true"]')).toBeTruthy();
    expect(action.getAttribute('data-page-header-mobile-icon-only')).toBe('true');
    expect(action.querySelector('[data-page-header-action-label="true"]')?.textContent).toBe('Создать');
  });
});
