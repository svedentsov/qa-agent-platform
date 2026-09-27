import { cleanup, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import type {
  PushProfileCatalog,
  PushProfileFamily,
} from '../pushProfileApi';
import { pushProfileKeys } from '../pushProfileQueryKeys';
import {
  createPushQualityTestClient,
  renderPushQualityTest,
} from '../pushQualityTestHarness';
import { PushProfileCatalogView } from './PushProfileCatalogPanel';

const projectId = '10000000-0000-0000-0000-000000000001';
const tableSettingsKey = 'table-settings-push-profile-v1-catalog';

const catalog: PushProfileCatalog = {
  contractVersion: 'push-quality-profile-api-v1',
  catalogVersion: 'push-profile-catalog-ru-v1',
  formSchemaVersion: 'push-profile-builder-form-v1',
  profileSchemaVersion: 'push-evaluation-profile-v2',
  readOnly: true,
  arbitraryJsonAccepted: false,
};

const family: PushProfileFamily = {
  profileFamilyId: '30000000-0000-0000-0000-000000000001',
  name: 'Профиль с длинным названием для проверки ширины',
  description: 'Описание профиля получает свободное место после остальных столбцов.',
  status: 'PUBLISHED',
  draftId: null,
  draftRevision: null,
  latestProfileId: '50000000-0000-0000-0000-000000000001',
  latestVersion: 1,
  defaultProfile: false,
  createdAt: '2026-08-03T23:59:58Z',
  updatedAt: '2026-08-04T00:00:00Z',
  updatedBy: 'test',
};

describe('PushProfileCatalogView table layout', () => {
  afterEach(() => {
    cleanup();
    localStorage.removeItem(tableSettingsKey);
    window.history.replaceState({}, '', '/');
  });

  it('keeps the name bounded for ellipsis, leaves the description flexible, and keeps compact tracks fixed', async () => {
    localStorage.removeItem(tableSettingsKey);
    const client = createPushQualityTestClient();
    client.setQueryData(pushProfileKeys.families(projectId), [family]);

    renderPushQualityTest(
      <PushProfileCatalogView
        projectId={projectId}
        catalog={catalog}
        canEdit={false}
      />,
      client,
    );

    const table = await screen.findByRole('table', { name: 'Профили проверок' });
    expect(screen.getByRole('link', { name: family.name }).getAttribute('title'))
      .toBe(family.name);
    expect(screen.getByText(family.description).getAttribute('title'))
      .toBe(family.description);
    const rowGroup = table.querySelector<HTMLElement>('[role="rowgroup"]');
    expect(rowGroup).not.toBeNull();
    const tracks = getComputedStyle(rowGroup!).gridTemplateColumns;

    expect(tracks).toContain('220px');
    expect(tracks).not.toContain('max-content');
    expect(tracks).toContain('minmax(280px, 1fr)');
    expect(tracks).toMatch(/32px 220px minmax\(280px, 1fr\) 82px 72px 112px 152px 152px/);
    expect(table.closest('[data-storybook-scroll-area="true"]')
      ?.getAttribute('data-scrollbar-orientation')).toBe('both');
  });
});
