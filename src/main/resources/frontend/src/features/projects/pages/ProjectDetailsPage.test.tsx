import {render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {ApiError} from '../../../api';
import type {ProjectDetail, ProjectUsageResponse} from '../projectTypes';

const router = vi.hoisted(() => ({
  search: '',
  navigate: vi.fn(),
}));

const detailQuery = vi.hoisted(() => ({
  data: undefined as unknown,
  error: null as unknown,
  isError: false,
  isLoading: false,
  refetch: vi.fn(),
}));

const usageQuery = vi.hoisted(() => ({
  data: undefined as unknown,
  refetch: vi.fn(),
}));

const commands = vi.hoisted(() => ({
  patch: {isPending: false, mutate: vi.fn()},
  archive: {isPending: false, mutate: vi.fn()},
  restore: {isPending: false, mutate: vi.fn()},
  remove: {isPending: false, mutate: vi.fn()},
}));

const dialogs = vi.hoisted(() => ({
  confirmAction: vi.fn(),
  alertAction: vi.fn(),
}));

const toast = vi.hoisted(() => ({
  success: vi.fn(),
  error: vi.fn(),
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => router,
}));

vi.mock('../hooks/useProjectResources', () => ({
  useProjectDetail: () => detailQuery,
  useProjectUsage: () => usageQuery,
}));

vi.mock('../hooks/useProjectCommands', () => ({
  useProjectCommands: () => commands,
}));

vi.mock('../../../components/confirmation/confirmAction', () => dialogs);

vi.mock('react-hot-toast', () => ({
  default: toast,
}));

import {ProjectDetailsPage} from './ProjectDetailsPage';

const PROJECT_ID = 'project-42';

const PROJECT: ProjectDetail = {
  id: PROJECT_ID,
  name: 'Проект Alpha',
  description: 'Описание проекта',
  confluenceUrl: 'https://confluence.example.test/display/PA',
  jiraProjectKey: 'PA',
  status: 'ACTIVE',
  createdBy: 'Иван Петров',
  createdAt: '2026-09-01T10:00:00Z',
  updatedAt: '2026-09-19T10:30:00Z',
  totalTestCases: 12,
  activeTestCases: 9,
  draftTestCases: 3,
  capabilities: {
    view: true,
    edit: false,
    archive: true,
    restore: false,
    delete: true,
  },
  usage: [
    {
      module: 'TESTING',
      label: 'Тесты',
      count: 12,
      countState: 'AVAILABLE',
      href: '/tms/projects/project-42',
      blocksDeletion: true,
    },
    {
      module: 'ISSUES',
      label: 'Задачи',
      count: null,
      countState: 'FORBIDDEN',
      href: '/issues/projects/project-42',
      blocksDeletion: false,
    },
    {
      module: 'AUDIT',
      label: 'Аудит',
      count: 3,
      countState: 'AVAILABLE',
      visible: false,
      blocksDeletion: false,
    },
  ],
  deletionBlockers: [],
  version: 3,
  etag: 'project-42-v3',
};

const DELETABLE_USAGE: ProjectUsageResponse = {
  projectId: PROJECT_ID,
  usage: PROJECT.usage,
  deletionBlockers: [],
  deletable: true,
};

type MutationCallbacks = {
  onSuccess?: () => void;
  onError?: (error: unknown) => void;
  onSettled?: () => void;
};

const renderPage = () => render(<ProjectDetailsPage projectId={PROJECT_ID} />);

describe('ProjectDetailsPage', () => {
  beforeEach(() => {
    router.search = '';
    router.navigate.mockReset();

    detailQuery.data = PROJECT;
    detailQuery.error = null;
    detailQuery.isError = false;
    detailQuery.isLoading = false;
    detailQuery.refetch.mockReset();

    usageQuery.data = undefined;
    usageQuery.refetch.mockReset();
    usageQuery.refetch.mockResolvedValue({data: DELETABLE_USAGE});

    Object.values(commands).forEach((mutation) => {
      mutation.isPending = false;
      mutation.mutate.mockReset();
    });

    dialogs.confirmAction.mockReset();
    dialogs.confirmAction.mockResolvedValue(true);
    dialogs.alertAction.mockReset();
    dialogs.alertAction.mockResolvedValue(undefined);
    toast.success.mockReset();
    toast.error.mockReset();
  });

  it('показывает состояние загрузки проекта', () => {
    detailQuery.data = undefined;
    detailQuery.isLoading = true;

    renderPage();

    expect(screen.getByText('Загружаем проект...')).not.toBeNull();
  });

  it('показывает сведения, внешнюю ссылку и доступное использование проекта', async () => {
    detailQuery.data = {
      ...PROJECT,
      deletionBlockers: [{code: 'TESTING', label: null, count: 12}],
    };
    const user = userEvent.setup();

    renderPage();

    expect(screen.getByRole('heading', {name: 'Проект Alpha'})).not.toBeNull();
    expect(screen.getByText('Описание проекта')).not.toBeNull();
    expect(screen.getByText('PA')).not.toBeNull();
    expect(screen.getByText('Иван Петров')).not.toBeNull();

    const confluenceLink = screen.getByRole('link', {name: /Открыть страницу/});
    expect(confluenceLink.getAttribute('href')).toBe('https://confluence.example.test/display/PA');
    expect(confluenceLink.getAttribute('target')).toBe('_blank');

    const usage = screen.getByRole('list', {name: 'Использование проекта'});
    expect(within(usage).getByText('Тестирование')).not.toBeNull();
    expect(within(usage).getByLabelText('Тестирование: 12')).not.toBeNull();
    expect(within(usage).getByLabelText('Задачи: Недоступно')).not.toBeNull();
    expect(screen.queryByText('Аудит')).toBeNull();
    expect(screen.getByText('Удаление недоступно')).not.toBeNull();

    await user.click(within(usage).getByRole('link', {name: 'Открыть раздел «Тестирование»'}));

    expect(router.navigate).toHaveBeenCalledWith('/tms/projects/project-42');
  });

  it('показывает понятную ошибку при конфликте 409 во время архивации', async () => {
    const conflict = new ApiError(
      409,
      {code: 'PROJECT_VERSION_CONFLICT'},
      'Conflict',
    );
    commands.archive.mutate.mockImplementation((
      _id: string,
      callbacks: MutationCallbacks,
    ) => {
      callbacks.onError?.(conflict);
      callbacks.onSettled?.();
    });
    const user = userEvent.setup();

    renderPage();
    await user.click(screen.getByRole('button', {name: 'Архивировать проект «Проект Alpha»'}));

    await waitFor(() => expect(commands.archive.mutate).toHaveBeenCalledWith(
      PROJECT_ID,
      expect.any(Object),
    ));
    expect(toast.error).toHaveBeenCalledWith(
      'Проект изменился. Обновите карточку и повторите действие',
    );
  });

  it('показывает ошибку при конфликте 409 во время удаления и не меняет маршрут', async () => {
    const conflict = new ApiError(
      409,
      {code: 'PROJECT_VERSION_CONFLICT'},
      'Conflict',
    );
    commands.remove.mutate.mockImplementation((
      _id: string,
      callbacks: MutationCallbacks,
    ) => {
      callbacks.onError?.(conflict);
      callbacks.onSettled?.();
    });
    const user = userEvent.setup();

    renderPage();
    await user.click(screen.getByRole('button', {name: 'Удалить проект «Проект Alpha»'}));

    await waitFor(() => expect(commands.remove.mutate).toHaveBeenCalledWith(
      PROJECT_ID,
      expect.any(Object),
    ));
    await waitFor(() => expect(dialogs.alertAction).toHaveBeenCalledWith({
      title: 'Удаление не выполнено',
      message: 'Проект изменился. Обновите карточку и повторите действие',
    }));
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('переходит в каталог после успешного удаления', async () => {
    commands.remove.mutate.mockImplementation((
      _id: string,
      callbacks: MutationCallbacks,
    ) => {
      callbacks.onSuccess?.();
      callbacks.onSettled?.();
    });
    const user = userEvent.setup();

    renderPage();
    await user.click(screen.getByRole('button', {name: 'Удалить проект «Проект Alpha»'}));

    await waitFor(() => expect(router.navigate).toHaveBeenCalledWith('/projects'));
    expect(usageQuery.refetch).toHaveBeenCalledTimes(1);
  });
});
