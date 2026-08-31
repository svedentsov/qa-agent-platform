import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import type { SkillRecord } from './skillLibrary';
import { SkillsPage } from './SkillsPage';

const routerMock = vi.hoisted(() => ({
  pathname: '/skills',
  navigate: vi.fn(),
}));

const libraryMock = vi.hoisted(() => ({
  archiveSkill: vi.fn(),
  commitSkillImport: vi.fn(),
  getSkillDetail: vi.fn(),
  loadSkills: vi.fn(),
  previewSkillImport: vi.fn(),
  readSkills: vi.fn(),
  saveSkill: vi.fn(),
  saveSkillVersion: vi.fn(),
  updateSkillMetadata: vi.fn(),
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: routerMock.pathname,
    search: '',
    sessionId: null,
    pendingPathname: null,
    pendingSearch: null,
    isNavigationPending: false,
    navigate: routerMock.navigate,
    replace: vi.fn(),
  }),
}));

vi.mock('./skillLibrary', async (importOriginal) => {
  const actual = await importOriginal<typeof import('./skillLibrary')>();
  return {
    ...actual,
    ...libraryMock,
    SKILLS_CHANGED_EVENT: 'test.skills.changed',
  };
});

const skill: SkillRecord = {
  id: 'skill-1',
  slug: 'review-helper',
  name: 'Review helper',
  description: 'Инструкции для ревью',
  skillMd: '# Review helper',
  sourceType: 'manual',
  status: 'active',
  visibility: 'workspace',
  version: '1',
  validationStatus: 'valid',
  validationMessages: [],
  attachedAgentsCount: 2,
  files: [],
  versions: [],
  bindings: [],
  createdAt: '2026-08-22T10:00:00.000Z',
  updatedAt: '2026-08-23T10:00:00.000Z',
};

beforeEach(() => {
  routerMock.pathname = '/skills';
  routerMock.navigate.mockReset();
  libraryMock.readSkills.mockReturnValue([skill]);
  libraryMock.loadSkills.mockResolvedValue([skill]);
  libraryMock.getSkillDetail.mockResolvedValue(skill);
});

afterEach(() => {
  cleanup();
  usePageTitleStore.setState({ title: null, toolbarComponent: null });
  vi.clearAllMocks();
});

describe('SkillsPage', () => {
  it('uses the global page header and preserves the searchable skill list', async () => {
    const user = userEvent.setup();
    const { container } = render(<SkillsPage />);

    expect(screen.getByRole('heading', { level: 1, name: 'Скилы' })).toBeTruthy();
    expect(container.querySelector('[data-app-page-header="true"]')).toBeTruthy();
    expect(screen.getByRole('table', { name: 'Скилы' })).toBeTruthy();
    expect(screen.getByText('Review helper')).toBeTruthy();
    expect(screen.getByRole('searchbox', { name: 'Поиск скилов' })).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Новый скил' }));

    expect(screen.getByRole('region', { name: 'Создание скила' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Создать вручную' })).toBeTruthy();
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('keeps the load failure visible and announced as page content', async () => {
    libraryMock.readSkills.mockReturnValue([]);
    libraryMock.loadSkills.mockRejectedValue(new Error('Сервис скилов недоступен'));

    render(<SkillsPage />);

    expect(await screen.findByText('Сервис скилов недоступен')).toBeTruthy();
    await waitFor(() => expect(libraryMock.loadSkills).toHaveBeenCalled());
    expect(screen.getByText('Скилов пока нет')).toBeTruthy();
  });
});
