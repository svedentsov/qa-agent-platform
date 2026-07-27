import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppPageHeader } from '../../components/fluent/AppPageHeader';
import {
  CompactHeaderSectionShell,
  isCompactHeaderSectionPath,
} from './CompactHeaderSectionShell';

describe('CompactHeaderSectionShell', () => {
  it('claims the requested sections and their child routes', () => {
    [
      '/users',
      '/users/user-1',
      '/access',
      '/data-tools',
      '/schedule',
      '/schedule/failures',
      '/schedule/reliability',
      '/schedule/mappings',
      '/schedule/list',
    ].forEach((path) => expect(isCompactHeaderSectionPath(path)).toBe(true));

    expect(isCompactHeaderSectionPath('/agents')).toBe(false);
    expect(isCompactHeaderSectionPath('/agentops/metrics-hub')).toBe(false);
  });

  it('makes a regular page header compact and sticky by default', () => {
    render(
      <CompactHeaderSectionShell>
        <AppPageHeader title="Пользователи" description="Управление доступом" />
      </CompactHeaderSectionShell>,
    );

    const header = screen.getByRole('banner');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.getAttribute('data-page-header-sticky')).toBe('true');
  });
});
