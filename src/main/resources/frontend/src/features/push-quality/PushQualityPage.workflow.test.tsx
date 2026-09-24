import {
  act,
  createEvent,
  fireEvent,
  screen,
  within,
  waitFor,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  PushEvaluationHistoryItem,
  PushEvaluationResponse,
} from './types';
import {
  cancelled,
  completed,
  draft,
  getPushApi,
  historyItem,
  openRunTab,
  project,
  renderPage,
  retryable,
  secondProject,
  started,
  waitForUploadReady,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage workflow lifecycle', () => {
  it('opens a project-bound preparation route before requesting a file or creating a run', async () => {
    const view = renderPage();
    const newAuditButton = await screen.findByRole('button', {
      name: 'Новый аудит',
    });
    await waitFor(() => expect(
      (newAuditButton as HTMLButtonElement).disabled,
    ).toBe(false));

    expect(view.container.querySelector('input[type="file"]')).toBeNull();
    fireEvent.click(newAuditButton);

    expect(await screen.findByRole('heading', {
      name: 'Настройте аудит',
    })).toBeTruthy();
    expect(window.location.pathname).toMatch(
      /^\/ai-agent-testing\/push-quality\/[0-9a-f-]{36}$/i,
    );
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(project.id);
    expect(screen.getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    })).toBeTruthy();
    expect(screen.getByRole('heading', {
      name: 'Предпросмотр строк файла',
    })).toBeTruthy();
    const emptyPreview = await screen.findByRole('table', {
      name: 'Пустой предпросмотр строк файла',
    });
    expect(within(emptyPreview).getByRole('columnheader', {
      name: 'Строка',
    })).toBeTruthy();
    expect(within(emptyPreview).getByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();
    expect(emptyPreview.querySelectorAll('[data-row-id]')).toHaveLength(0);
    expect(within(emptyPreview).getByText(
      'Выберите CSV или XLSX, чтобы увидеть строки файла.',
    )).toBeTruthy();
    expect(screen.queryByRole('searchbox', { name: 'Поиск по строкам' }))
      .toBeNull();
    expect(screen.queryByRole('button', { name: 'Экспорт строк файла' }))
      .toBeNull();
    expect(screen.queryByRole('button', { name: 'Обновить строки файла' }))
      .toBeNull();
    expect(screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    })).toBeTruthy();
    expect(screen.getByRole('tab', { name: 'Настройка' })).toBeTruthy();
    const emptySetupPanel = screen.getByRole('tabpanel', {
      name: 'Настройка',
    });
    for (const header of [
      'push_title', 'push_text', 'id', 'insight_title', 'insight_description',
    ]) {
      const mapping = within(emptySetupPanel).getByRole('combobox', {
        name: `Колонка для ${header}`,
      }) as HTMLSelectElement;
      expect(mapping.disabled).toBe(true);
      expect(mapping.options).toHaveLength(1);
      expect(mapping.getAttribute('aria-describedby')).toBeTruthy();
    }
    expect(within(emptySetupPanel).getByLabelText(
      'Контекст кампании (необязательно)',
    )).toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Запустить аудит',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(pushApi.getPushEvaluationStatus).not.toHaveBeenCalled();
    expect(pushApi.getPushEvaluationDraftPreview).not.toHaveBeenCalled();
    expect(pushApi.downloadPushSourceCsv).not.toHaveBeenCalled();
    expect(pushApi.uploadPushEvaluationCsv).not.toHaveBeenCalled();
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();

    view.unmount();
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Настройте аудит',
    })).toBeTruthy();
    const reloadedPreview = await screen.findByRole('table', {
      name: 'Пустой предпросмотр строк файла',
    });
    expect(reloadedPreview.querySelectorAll('[data-row-id]'))
      .toHaveLength(0);
    expect(pushApi.getPushEvaluationStatus).not.toHaveBeenCalled();
    expect(pushApi.getPushEvaluationDraftPreview).not.toHaveBeenCalled();
    expect(pushApi.uploadPushEvaluationCsv).not.toHaveBeenCalled();
  });

  it('keeps upload as a draft and starts only after the explicit action', async () => {
    const view = renderPage();
    expect(screen.getByRole('button', {
      name: 'Новый аудит',
    })).toBeTruthy();
    expect(view.container.querySelector('input[type="file"]')).toBeNull();
    expect(pushApi.uploadPushEvaluationCsv).not.toHaveBeenCalled();
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
    expect(screen.queryByText('Необязательные колонки Tone of Voice (v3)'))
      .toBeNull();
    expect(screen.getByRole('tablist', {
      name: 'Разделы аудита push-контента',
    })).toBeTruthy();
    expect((screen.getByRole('combobox', {
      name: 'Разделы аудита push-контента',
    }) as HTMLSelectElement).value).toBe('audits');
    expect(screen.queryByText('Профиль оценки')).toBeNull();
    expect(screen.queryByRole('list', { name: 'Этапы аудита' })).toBeNull();

    await waitForUploadReady();
    expect(await screen.findByRole('heading', {
      name: 'Настройте аудит',
    })).toBeTruthy();
    expect(screen.getByText(
      'Выберите CSV или XLSX; предпросмотр появится после загрузки.',
    )).toBeTruthy();
    expect(pushApi.getPushEvaluationStatus).not.toHaveBeenCalled();
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(project.id);
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      ['user_id,title,description\nrecipient-1,Скидка,Только сегодня'],
      'pushes.csv',
      { type: 'text/csv' },
    );
    fireEvent.change(input, { target: { files: [file] } });

    expect(await screen.findByText(
      /Файл загружен — оценка ещё не запущена/,
    )).toBeTruthy();
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/${draft.runId}`,
    );
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(project.id);
    expect(within(screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    })).getAllByRole('link').map(link => link.textContent?.trim())
    ).toEqual(['Обзор']);
    expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledWith(project.id, file);
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
    expect(await screen.findByText('customer-42')).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    })).toBeTruthy();
    expect(screen.queryByText(/Выбор другого файла заменит файл этого черновика/))
      .toBeNull();
    expect(screen.queryByText('Название и описание сохранены.')).toBeNull();
    expect(screen.queryByText(
      'Название — до 160 символов; описание — до 1000.',
    )).toBeNull();

    const pendingLayout = view.container.querySelector(
      '[data-pending-audit-layout="stacked"]',
    );
    const pendingMain = pendingLayout?.querySelector(
      '[data-pending-audit-main="true"]',
    );
    const pendingSettings = pendingLayout?.querySelector(
      '[data-pending-audit-settings="true"]',
    );
    const previewTable = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    const setupHeading = screen.getByRole('heading', {
      name: 'Настройте аудит',
    });
    const setupRegion = screen.getByRole('complementary', {
      name: 'Настройка аудита',
    });
    const setupFeedback = setupRegion.querySelector(
      '[data-run-setup-feedback="true"]',
    );
    expect(setupHeading.parentElement?.parentElement?.nextElementSibling)
      .toBe(setupFeedback);
    const overviewTarget = setupFeedback?.querySelector(
      '#push-quality-section-overview',
    );
    expect(overviewTarget).toBeTruthy();
    const fileButton = within(setupRegion).getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    });
    const fileName = fileButton.parentElement?.querySelector('span[title]');
    expect(fileName?.getAttribute('title')).toBe(fileName?.textContent);
    expect(pendingMain?.contains(previewTable)).toBe(true);
    expect(pendingSettings?.contains(setupHeading)).toBe(true);
    expect(pendingSettings).toBe(setupRegion);
    expect(pendingLayout?.firstElementChild).toBe(pendingSettings);
    expect(pendingSettings?.querySelector('details')).toBeNull();
    const detailSetupPanel = screen.getByRole('tabpanel', {
      name: 'Настройка',
    });
    for (const header of [
      'push_title', 'push_text', 'id', 'insight_title', 'insight_description',
    ]) {
      expect(within(detailSetupPanel).getByRole('combobox', {
        name: `Колонка для ${header}`,
      })).toBeTruthy();
    }
    expect(setupHeading.compareDocumentPosition(previewTable)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(screen.queryByRole('separator', {
      name: 'Изменить ширину панели настройки аудита',
    })).toBeNull();
    expect(previewTable.closest('[data-table-section="true"]')).toBeTruthy();
    expect(screen.getByRole('heading', {
      name: 'Предпросмотр строк файла',
    })).toBeTruthy();
    expect(screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    })).toBeTruthy();
    expect(screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Фильтры строк' })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Экспорт строк файла',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Обновить строки файла',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: /Настройка колонок:/,
    })).toBeTruthy();
    expect(within(previewTable).getByRole('columnheader', {
      name: 'Строка',
    })).toBeTruthy();
    expect(await within(previewTable).findByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();

    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    expect(startButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    expect(screen.getAllByRole('button', { name: 'Запустить аудит' }))
      .toHaveLength(1);
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);

    await waitFor(() => {
      expect(pushApi.startPushEvaluation).toHaveBeenCalledTimes(1);
    });
    expect(pushApi.startPushEvaluation).toHaveBeenCalledWith(
      expect.objectContaining({
        ...draft,
        apiVersion: 'v1',
      }),
      expect.objectContaining({
        evaluationProfileId:
          '30000000-0000-0000-0000-000000000001',
      }),
      expect.any(String),
    );
    const startRequest = vi.mocked(pushApi.startPushEvaluation).mock.calls[0][1];
    expect(startRequest).not.toHaveProperty('campaignType');
    expect(startRequest).not.toHaveProperty('locale');
    expect(startRequest).not.toHaveProperty('platform');
    expect(startRequest).not.toHaveProperty('providerProfileId');
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', draft.runId],
    )).toEqual(started));
    expect(screen.queryByText('Проверяем структуру и данные')).toBeNull();
  });

  it('saves audit metadata typed before upload before enabling start and restores it on reload', async () => {
    const createdDraft = {
      ...draft,
      sourceFilename: 'metadata-flow.csv',
      auditName: 'metadata-flow.csv',
    };
    const savedDraft = {
      ...createdDraft,
      auditName: 'Campaign review',
      auditDescription: 'Review prepared campaign copy',
      etag: '"push-draft-metadata-v2"',
    };
    let resolveMetadata!: (value: PushEvaluationResponse) => void;
    const pendingMetadata = new Promise<PushEvaluationResponse>((resolve) => {
      resolveMetadata = resolve;
    });
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockResolvedValueOnce(createdDraft);
    vi.mocked(pushApi.updatePushEvaluationMetadata)
      .mockReturnValueOnce(pendingMetadata);

    const view = renderPage();
    await waitForUploadReady();
    const nameInput = screen.getByRole('textbox', {
      name: 'Название аудита',
    }) as HTMLInputElement;
    const descriptionInput = screen.getByRole('textbox', {
      name: 'Описание аудита',
    }) as HTMLTextAreaElement;
    fireEvent.change(nameInput, { target: { value: 'Campaign review' } });
    fireEvent.change(descriptionInput, {
      target: { value: 'Review prepared campaign copy' },
    });
    expect(pushApi.updatePushEvaluationMetadata).not.toHaveBeenCalled();

    const file = new File([], 'metadata-flow.csv', { type: 'text/csv' });
    fireEvent.change(view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement, { target: { files: [file] } });
    await waitFor(() => expect(pushApi.updatePushEvaluationMetadata)
      .toHaveBeenCalledWith(
        createdDraft.runId,
        {
          auditName: 'Campaign review',
          auditDescription: 'Review prepared campaign copy',
        },
        createdDraft.etag,
      ));
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    }) as HTMLButtonElement;
    expect(startButton.disabled).toBe(true);
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();

    await act(async () => {
      resolveMetadata(savedDraft);
      await pendingMetadata;
    });
    await waitFor(() => expect(startButton.disabled).toBe(false));
    expect(nameInput.value).toBe('Campaign review');
    expect(descriptionInput.value).toBe('Review prepared campaign copy');
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();

    view.unmount();
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValueOnce(savedDraft);
    renderPage(savedDraft.runId);
    const reloadedName = await screen.findByRole('textbox', {
      name: 'Название аудита',
    }) as HTMLInputElement;
    const reloadedDescription = screen.getByRole('textbox', {
      name: 'Описание аудита',
    }) as HTMLTextAreaElement;
    await waitFor(() => {
      expect(reloadedName.value).toBe('Campaign review');
      expect(reloadedDescription.value).toBe('Review prepared campaign copy');
    });
  });

  it('accepts an XLSX file through the same upload workflow', async () => {
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      [new Uint8Array([0x50, 0x4b, 0x03, 0x04])],
      'pushes.xlsx',
      {
        type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      },
    );

    expect(input.accept).toContain('.xlsx');
    fireEvent.change(input, { target: { files: [file] } });

    await waitFor(() => expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledWith(project.id, file));
    expect(screen.queryByText(/Нужен файл с расширением/)).toBeNull();
  });

  it('preselects the default profile even when it is not first in the catalog', async () => {
    const firstProfile = {
      id: '30000000-0000-0000-0000-000000000010',
      profileFamilyId: '30000000-0000-0000-0000-000000000011',
      name: 'First non-default profile',
      version: 1,
      defaultProfile: false,
      aiMode: 'ADVISORY' as const,
      apiVersion: 'v1' as const,
    };
    const defaultProfile = {
      ...firstProfile,
      id: '30000000-0000-0000-0000-000000000020',
      profileFamilyId: '30000000-0000-0000-0000-000000000021',
      name: 'Default Tone of Voice profile',
      version: 2,
      defaultProfile: true,
      apiVersion: 'v1' as const,
    };
    vi.mocked(pushApi.listPushEvaluationProfiles)
      .mockResolvedValue([firstProfile, defaultProfile]);
    const view = renderPage();
    await waitForUploadReady();
    await waitFor(() => expect(pushApi.listPushEvaluationProfiles)
      .toHaveBeenCalledWith(project.id));
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      ['user_id,title,description\nu-1,Title,Body'],
      'default-profile.csv',
      { type: 'text/csv' },
    );

    fireEvent.change(input, { target: { files: [file] } });

    await waitFor(() => expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledWith(project.id, file));
    expect(await screen.findByRole('option', {
      name: 'Default Tone of Voice profile · v2 · По умолчанию',
      selected: true,
    })).toBeTruthy();
  });

  it('keeps profile changes local after upload and starts with the selected V1 profile', async () => {
    const v1Profile = {
      id: '30000000-0000-0000-0000-000000000001',
      profileFamilyId: '30000000-0000-0000-0000-000000000011',
      name: 'Legacy profile',
      version: 1,
      defaultProfile: true,
      aiMode: 'ADVISORY' as const,
      apiVersion: 'v1' as const,
    };
    const v3Profile = {
      ...v1Profile,
      id: '30000000-0000-0000-0000-000000000003',
      name: 'Tone of Voice profile',
      version: 3,
      defaultProfile: false,
      apiVersion: 'v1' as const,
    };
    vi.mocked(pushApi.listPushEvaluationProfiles)
      .mockResolvedValue([v1Profile, v3Profile]);
    const view = renderPage();
    await waitForUploadReady();
    await waitFor(() => expect(pushApi.listPushEvaluationProfiles)
      .toHaveBeenCalledWith(project.id));
    await act(async () => {
      await vi.mocked(pushApi.listPushEvaluationProfiles).mock.results[0].value;
    });
    const file = new File(
      ['user_id,title,description\nu-1,Title,Body'],
      'transport.csv',
      { type: 'text/csv' },
    );
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;

    fireEvent.change(input, { target: { files: [file] } });
    await waitFor(() => expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledTimes(1));
    await act(async () => {
      await vi.mocked(pushApi.uploadPushEvaluationCsv).mock.results[0].value;
    });
    const v3ProfileOption = await screen.findByRole('option', {
      name: /Tone of Voice profile/,
    });
    fireEvent.change(v3ProfileOption.parentElement!, {
      target: { value: v3Profile.id },
    });

    expect(pushApi.uploadPushEvaluationCsv).toHaveBeenCalledTimes(1);
    expect(vi.mocked(pushApi.uploadPushEvaluationCsv).mock.calls).toEqual([
      [project.id, file],
    ]);
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);

    await waitFor(() => expect(pushApi.startPushEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.startPushEvaluation).toHaveBeenCalledWith(
      expect.objectContaining({ apiVersion: 'v1' }),
      expect.objectContaining({ evaluationProfileId: v3Profile.id }),
      expect.any(String),
    );
    expect(pushApi.uploadPushEvaluationCsv).toHaveBeenCalledTimes(1);
  });

  it('keeps the current draft and URL while replacing its source file', async () => {
    const replacementDraft = {
      ...draft,
      sourceFilename: 'replacement.csv',
      etag: '"push-draft-replaced"',
    };
    let resolveReplacement!: (value: PushEvaluationResponse) => void;
    const pendingReplacement = new Promise<PushEvaluationResponse>((resolve) => {
      resolveReplacement = resolve;
    });
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockResolvedValueOnce({ ...draft, sourceFilename: 'first.csv', auditName: 'first.csv' });
    vi.mocked(pushApi.replacePushEvaluationSource)
      .mockReturnValueOnce(pendingReplacement);

    const view = renderPage();
    await waitForUploadReady();
    const initialInput = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const firstFile = new File([], 'first.csv', { type: 'text/csv' });
    fireEvent.change(initialInput, { target: { files: [firstFile] } });

    expect(await screen.findByText('customer-42')).toBeTruthy();
    const startButton = screen.getByRole('button', {
      name: 'Запустить аудит',
    }) as HTMLButtonElement;
    await waitFor(() => expect(startButton.disabled).toBe(false));
    const previewCallsBeforeReplacement = vi.mocked(
      pushApi.getPushEvaluationDraftPreview,
    ).mock.calls.length;
    expect(screen.getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    })).toBeTruthy();

    const secondFile = new File([], 'replacement.csv', {
      type: 'text/csv',
    });
    const replacementInput = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    expect(replacementInput.disabled).toBe(false);
    fireEvent.change(replacementInput, { target: { files: [secondFile] } });
    await waitFor(() => expect(pushApi.replacePushEvaluationSource)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.replacePushEvaluationSource).toHaveBeenCalledWith(
      draft.runId,
      secondFile,
      draft.etag,
    );
    await waitFor(() => expect(startButton.disabled).toBe(true));
    expect(screen.queryByText('customer-42')).toBeNull();
    const replacementPreview = await screen.findByRole('table', {
      name: 'Пустой предпросмотр строк файла',
    });
    expect(within(replacementPreview).getByRole('columnheader', {
      name: 'Строка',
    })).toBeTruthy();
    expect(within(replacementPreview).getByRole('columnheader', {
      name: 'Заголовок пуша',
    })).toBeTruthy();
    expect(replacementPreview.querySelectorAll('[data-row-id]'))
      .toHaveLength(0);
    expect(within(replacementPreview).getByText(
      'Выберите CSV или XLSX, чтобы увидеть строки файла.',
    )).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Экспорт строк файла' }))
      .toBeNull();
    expect(screen.queryByRole('button', { name: 'Обновить строки файла' }))
      .toBeNull();
    expect(vi.mocked(pushApi.getPushEvaluationDraftPreview).mock.calls)
      .toHaveLength(previewCallsBeforeReplacement);
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();

    await act(async () => {
      resolveReplacement(replacementDraft);
      await pendingReplacement;
    });

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/${draft.runId}`,
    ));
    expect(new URLSearchParams(window.location.search).get('projectId'))
      .toBe(project.id);
    expect(within(screen.getByRole('complementary', {
      name: 'Настройка аудита',
    })).getByText('replacement.csv')).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Настройте аудит' }))
      .toBeTruthy();
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
  });

  it('waits for metadata save before replacing the source with the refreshed ETag', async () => {
    const metadataSavedDraft = {
      ...draft,
      auditName: 'Updated audit title',
      auditDescription: null,
      etag: '"push-draft-metadata-v2"',
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValueOnce(draft);
    let resolveMetadata!: (value: PushEvaluationResponse) => void;
    const pendingMetadata = new Promise<PushEvaluationResponse>((resolve) => {
      resolveMetadata = resolve;
    });
    vi.mocked(pushApi.updatePushEvaluationMetadata)
      .mockReturnValueOnce(pendingMetadata);
    vi.mocked(pushApi.replacePushEvaluationSource)
      .mockResolvedValueOnce({
        ...metadataSavedDraft,
        sourceFilename: 'replacement.csv',
        etag: '"push-draft-source-v3"',
      });

    const view = renderPage(draft.runId);
    const nameInput = await screen.findByRole('textbox', {
      name: 'Название аудита',
    }) as HTMLInputElement;
    fireEvent.change(nameInput, { target: { value: 'Updated audit title' } });

    await waitFor(() => expect(pushApi.updatePushEvaluationMetadata)
      .toHaveBeenCalledWith(
        draft.runId,
        { auditName: 'Updated audit title', auditDescription: null },
        draft.etag,
      ));
    const chooseFileButton = screen.getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    }) as HTMLButtonElement;
    expect(chooseFileButton.disabled).toBe(true);
    expect(pushApi.replacePushEvaluationSource).not.toHaveBeenCalled();

    await act(async () => {
      resolveMetadata(metadataSavedDraft);
      await pendingMetadata;
    });
    await waitFor(() => expect(chooseFileButton.disabled).toBe(false));

    const replacementFile = new File([], 'replacement.csv', {
      type: 'text/csv',
    });
    fireEvent.change(view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement, { target: { files: [replacementFile] } });
    await waitFor(() => expect(pushApi.replacePushEvaluationSource)
      .toHaveBeenCalledWith(
        draft.runId,
        replacementFile,
        metadataSavedDraft.etag,
      ));
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
  });

  it('restores the previous preview and start readiness after a failed replacement', async () => {
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockResolvedValueOnce({ ...draft, sourceFilename: 'first.csv', auditName: 'first.csv' });
    vi.mocked(pushApi.replacePushEvaluationSource)
      .mockRejectedValueOnce(new Error('replacement upload failed'));

    const view = renderPage();
    await waitForUploadReady();
    let input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File([], 'first.csv', { type: 'text/csv' })],
      },
    });
    expect(await screen.findByText('customer-42')).toBeTruthy();

    input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File([], 'second.csv', { type: 'text/csv' })],
      },
    });
    expect(await screen.findByText(/Не удалось выполнить запрос/)).toBeTruthy();
    const setupFeedback = view.container.querySelector(
      '[data-run-setup-feedback="true"]',
    );
    expect(setupFeedback?.textContent).toContain('Не удалось выполнить запрос');
    expect((screen.getByRole('button', {
      name: 'Запустить аудит',
    }) as HTMLButtonElement).disabled).toBe(false);
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
    expect(await screen.findByText('customer-42')).toBeTruthy();
    expect(within(screen.getByRole('complementary', {
      name: 'Настройка аудита',
    })).getByText('first.csv')).toBeTruthy();
    expect(screen.getByText(/Не удалось выполнить запрос/)).toBeTruthy();
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
  });

  it('ignores a late upload response after the project changes', async () => {
    let resolveUpload!: (value: PushEvaluationResponse) => void;
    const pendingUpload = new Promise<PushEvaluationResponse>((resolve) => {
      resolveUpload = resolve;
    });
    vi.mocked(pushApi.listPushEvaluationProjects)
      .mockResolvedValue([project, secondProject]);
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockReturnValue(pendingUpload);

    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    expect(input.hidden).toBe(true);

    fireEvent.change(input, {
      target: {
        files: [new File(['a,b,c'], 'pushes.csv', { type: 'text/csv' })],
      },
    });
    await waitFor(() => expect(input.disabled).toBe(true));

    const secondProjectItem = screen.getByText(secondProject.name)
      .closest('[data-navigation-list-item="true"]');
    expect(secondProjectItem).toBeTruthy();
    fireEvent.click(within(secondProjectItem as HTMLElement).getByRole(
      'button',
      { name: /Desktop campaigns/ },
    ));
    await waitForUploadReady();

    await act(async () => {
      resolveUpload(draft);
      await pendingUpload;
    });

    expect(screen.queryByText(
      /Файл загружен — оценка ещё не запущена/,
    )).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Выбрать CSV или XLSX',
    })).toBeTruthy();
  });

  it('keeps the configured draft visible when start fails', async () => {
    vi.mocked(pushApi.startPushEvaluation)
      .mockRejectedValue(new Error('DRAFT_VERSION_MISMATCH'));
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File(['a,b,c'], 'pushes.csv', { type: 'text/csv' })],
      },
    });
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);

    expect(await screen.findByText(
      'Не удалось выполнить запрос. Техническая причина: '
      + 'DRAFT_VERSION_MISMATCH',
    )).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Настройте аудит' }))
      .toBeTruthy();
    expect(screen.queryByText('Шаг 2')).toBeNull();
    expect(screen.queryByText('Предварительная проверка')).toBeNull();
    for (const removedField of [
      'Тип кампании',
      'Локаль',
      'Платформа',
      'Провайдер',
    ]) {
      expect(screen.queryByLabelText(removedField)).toBeNull();
    }
  });

  it('shows persisted diagnostics and retries only the retryable stage', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(retryable);
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File(['a,b,c'], 'pushes.csv', { type: 'text/csv' })],
      },
    });
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', draft.runId],
    )).toEqual(started));
    await view.queryClient.refetchQueries({
      queryKey: ['push-quality-run', draft.runId],
    });

    const retryButton = await screen.findByRole('button', {
      name: 'Повторить этап',
    });
    expect(retryButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    expect(screen.queryByText('Ожидает повтора')).toBeNull();
    expect(screen.queryByText('DETERMINISTIC_TIMEOUT')).toBeNull();

    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledWith(draft.runId, expect.any(String)));
    expect(vi.mocked(pushApi.retryPushEvaluation).mock.calls[0][1]).toMatch(
      /^push-op-v1:run-retry:g1:[0-9a-f-]{36}$/,
    );
  });

  it('replays a lost retry response and rotates after the job advances', async () => {
    const advancedRetryable: PushEvaluationResponse = {
      ...retryable,
      job: {
        ...retryable.job!,
        attemptCount: 3,
        nextAttemptAt: '2026-07-28T00:04:00Z',
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(retryable);
    vi.mocked(pushApi.retryPushEvaluation)
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValue({
        runId: retryable.runId,
        command: 'RETRY_TECHNICAL_FAILURE',
        runStatus: 'EVALUATING',
        jobStatus: 'QUEUED',
        checkpointRowNumber: 1,
        reasonCode: 'TECHNICAL_RETRY_QUEUED',
        occurredAt: '2026-07-28T00:04:00Z',
        statusUrl: retryable.statusUrl,
      });

    const view = renderPage(retryable.runId);
    const retryButton = await screen.findByRole('button', {
      name: 'Повторить этап',
    });
    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(
      (retryButton as HTMLButtonElement).disabled,
    ).toBe(false));

    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(advancedRetryable);
    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledTimes(2));
    const firstKey = vi.mocked(
      pushApi.retryPushEvaluation,
    ).mock.calls[0][1];
    const replayedKey = vi.mocked(
      pushApi.retryPushEvaluation,
    ).mock.calls[1][1];
    expect(firstKey).toMatch(
      /^push-op-v1:run-retry:g1:[0-9a-f-]{36}$/,
    );
    expect(replayedKey).toBe(firstKey);
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', retryable.runId],
    )).toEqual(advancedRetryable));
    await waitFor(() => expect(
      (retryButton as HTMLButtonElement).disabled,
    ).toBe(false));

    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledTimes(3));
    const advancedKey = vi.mocked(
      pushApi.retryPushEvaluation,
    ).mock.calls[2][1];
    expect(advancedKey).toMatch(
      /^push-op-v1:run-retry:g2:[0-9a-f-]{36}$/,
    );
    expect(advancedKey).not.toBe(firstKey);
  });

  it('derives live row count and percentage from the current job checkpoint', async () => {
    const liveRun: PushEvaluationResponse = {
      ...started,
      totalRows: 100_000,
      progress: 0,
      processedRows: 0,
      job: {
        status: 'RUNNING',
        checkpointRowNumber: 32_768,
        attemptCount: 1,
        nextAttemptAt: null,
        failureCode: null,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(liveRun);

    const { container } = renderPage(liveRun.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(within(rail).getByText('33%')).toBeTruthy();
    expect(within(rail).getByText(
      '32 768 из 100 000 строк обработано',
    )).toBeTruthy();
    expect(Number(within(rail).getByRole('progressbar', {
      name: 'Прогресс промежуточного результата',
    }).getAttribute('aria-valuenow'))).toBeCloseTo(0.32768);
    expect(container.querySelector('[data-status="VALIDATING"]')).toBeNull();
    expect(screen.queryByText('Шаг 3')).toBeNull();
  });

  it('omits the duplicated run status card while preserving the overview anchor', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    const { container } = renderPage(completed.runId);
    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(container.querySelector('#push-quality-section-overview'))
      .toBeTruthy();
    expect(container.querySelector('[data-status="COMPLETED"]')).toBeNull();
    expect(screen.queryByText('Текущий файл')).toBeNull();
    expect(screen.queryByText('Снимок метрик:')).toBeNull();
    expect(within(rail).getByText('72,0')).toBeTruthy();
  });

  it('keeps and opens the status history inside the final score card', async () => {
    const completedWithHistory: PushEvaluationResponse = {
      ...completed,
      timeline: [{
        sequenceNumber: 1,
        previousStatus: 'AGGREGATING',
        newStatus: 'COMPLETED',
        reasonCode: 'EVALUATION_COMPLETED',
        occurredAt: '2026-07-28T00:05:00Z',
      }],
    };
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(completedWithHistory);

    renderPage(completedWithHistory.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    const scoreCard = within(rail).getByLabelText('Итог аудита');
    const summary = within(scoreCard).getByText('История состояний · 1');
    const history = summary.closest('details') as HTMLDetailsElement;

    expect(history.open).toBe(false);
    expect(scoreCard.contains(history)).toBe(true);
    expect(screen.getAllByText('История состояний · 1')).toHaveLength(1);

    fireEvent.click(summary);

    await waitFor(() => expect(history.open).toBe(true));
    expect(screen.getByText('Аудит завершён')).toBeTruthy();
  });

  it('keeps the audit context in a dedicated summary rail', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    const { container } = renderPage(completed.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(rail.getAttribute('data-summary-rail')).toBe('true');
    expect(within(rail).getByLabelText('Итог аудита')
      .getAttribute('data-score-tone')).toBe('average');
    expect(container.querySelector(
      '[data-run-summary="true"]',
    )).toBeTruthy();
    const resizeHandle = screen.getByRole('separator', {
      name: 'Изменить ширину сводки аудита',
    });
    expect(resizeHandle.getAttribute('aria-orientation')).toBe('vertical');
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('260');
    fireEvent.keyDown(resizeHandle, { key: 'ArrowLeft' });
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('284');
    fireEvent.keyDown(resizeHandle, { key: 'Home' });
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('260');
    fireEvent.keyDown(resizeHandle, { key: 'End' });
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('520');
    fireEvent.doubleClick(resizeHandle);
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('260');
    const pointerDown = createEvent.pointerDown(resizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(pointerDown, {
      button: { value: 0 },
      clientX: { value: 700 },
      detail: { value: 1 },
      pointerId: { value: 8 },
    });
    fireEvent(resizeHandle, pointerDown);
    const pointerMove = createEvent.pointerMove(resizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(pointerMove, {
      buttons: { value: 1 },
      clientX: { value: 660 },
      pointerId: { value: 8 },
    });
    fireEvent(resizeHandle, pointerMove);
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('300');
    const pointerUp = createEvent.pointerUp(resizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperty(pointerUp, 'pointerId', { value: 8 });
    fireEvent(resizeHandle, pointerUp);
    expect(within(rail).getByText('72,0')).toBeTruthy();
    expect(within(rail).getByText('из 100')).toBeTruthy();
    expect(within(rail).getAllByText('Требует проверки').length)
      .toBeGreaterThan(0);
    expect(within(rail).getByText('Проверено строк')).toBeTruthy();
    expect(within(rail).getByText('Версия решения')).toBeTruthy();
    expect(within(rail).queryAllByRole('separator')).toHaveLength(0);
    const railTabs = within(rail).getByRole('tablist', {
      name: 'Навигация правой области аудита',
    });
    const summaryTab = within(railTabs).getByRole('tab', { name: 'Сводка' });
    const evidenceTab = within(railTabs).getByRole('tab', { name: 'Доказательства' });
    expect(summaryTab.getAttribute('aria-selected')).toBe('true');
    fireEvent.click(evidenceTab);
    expect(evidenceTab.getAttribute('aria-selected')).toBe('true');
    expect(within(rail).getByRole('tabpanel', { name: 'Доказательства' })).toBeTruthy();
    expect(within(rail).getByText('Информация о запуске')).toBeTruthy();
    fireEvent.click(summaryTab);
    expect(summaryTab.getAttribute('aria-selected')).toBe('true');
    expect(within(rail).getByText('Проверено строк')).toBeTruthy();
    expect(within(rail).queryByRole('button', {
      name: 'Открыть строки файла',
    })).toBeNull();
    expect(within(rail).queryByRole('button', {
      name: 'Открыть расчёт оценки',
    })).toBeNull();
  });

  it('shows saved intermediate progress while the final score is unavailable', async () => {
    const inProgressRun: PushEvaluationResponse = {
      ...retryable,
      totalRows: 80,
      processedRows: 23,
      progress: 23 / 80,
      totalScore: null,
      verdict: null,
      job: {
        ...retryable.job!,
        checkpointRowNumber: 23,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(inProgressRun);

    renderPage(inProgressRun.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(within(rail).getByText('Промежуточный результат')).toBeTruthy();
    expect(within(rail).getByText('29%')).toBeTruthy();
    expect(within(rail).getByText('23 из 80 строк обработано')).toBeTruthy();
    expect(within(rail).getByText('Результат формируется')).toBeTruthy();
    expect(within(rail).queryByText('Нет данных')).toBeNull();
    expect(within(rail).getByRole('progressbar', {
      name: 'Прогресс промежуточного результата',
    }).getAttribute('aria-valuenow')).toBe('0.2875');

    const runNavigation = screen.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    expect(within(runNavigation).getAllByRole('link').map(link => link.textContent))
      .toEqual(['Обзор', 'Строки файла', 'Проверки', 'Все проверки']);

    const intermediateOverview = document.querySelector<HTMLElement>(
      '[data-run-intermediate-overview="true"]',
    );
    expect(intermediateOverview).toBeTruthy();
    expect(intermediateOverview?.id).toBe('push-quality-section-overview');
    expect(document.querySelectorAll('#push-quality-section-overview'))
      .toHaveLength(1);
    expect(within(intermediateOverview!).getByRole('heading', {
      name: 'Промежуточные итоги',
    })).toBeTruthy();
    expect(within(intermediateOverview!).getByText('23')).toBeTruthy();
    expect(within(intermediateOverview!).getByText('из 80')).toBeTruthy();
    expect(within(intermediateOverview!).getByText('29%')).toBeTruthy();
    expect(within(intermediateOverview!).getByRole('progressbar', {
      name: 'Прогресс промежуточных итогов',
    }).getAttribute('aria-valuenow')).toBe('0.2875');

    const sourceRowsSection = document.getElementById(
      'push-quality-section-sourceRows',
    );
    expect(sourceRowsSection).toBeTruthy();
    expect(intermediateOverview!.compareDocumentPosition(sourceRowsSection!))
      .toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  });

  it('shows a provisional score for a stopped audit with processed rows', async () => {
    const stoppedRun: PushEvaluationResponse = {
      ...cancelled,
      totalRows: 358,
      processedRows: 40,
      progress: 0.1,
      totalScore: 94.375,
      verdict: null,
      job: {
        ...cancelled.job!,
        checkpointRowNumber: 40,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(stoppedRun);

    renderPage(stoppedRun.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(within(rail).getByText('Промежуточная оценка')).toBeTruthy();
    expect(within(rail).getByText('94,4')).toBeTruthy();
    expect(within(rail).getByText('40 из 358 строк обработано')).toBeTruthy();
    expect(within(rail).getByText('Доступна обработанная часть')).toBeTruthy();
    expect(Number(within(rail).getByRole('progressbar', {
      name: 'Прогресс промежуточного результата',
    }).getAttribute('aria-valuenow'))).toBeCloseTo(40 / 358);

    const intermediateOverview = document.querySelector<HTMLElement>(
      '[data-run-intermediate-overview="true"]',
    );
    expect(intermediateOverview).toBeTruthy();
    expect(within(intermediateOverview!).getByText('11%')).toBeTruthy();
  });

  it('uses the reset checkpoint instead of a previous live-stage snapshot', async () => {
    const resetStageRun: PushEvaluationResponse = {
      ...started,
      status: 'EVALUATING',
      totalRows: 100_000,
      progress: 0.1,
      processedRows: 100_000,
      job: {
        status: 'QUEUED',
        checkpointRowNumber: 0,
        attemptCount: 0,
        nextAttemptAt: '2026-07-28T00:02:00Z',
        failureCode: null,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(resetStageRun);

    renderPage(resetStageRun.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(within(rail).getByText(
      'Оценка появится после обработки первых строк',
    )).toBeTruthy();
    expect(within(rail).queryByRole('progressbar')).toBeNull();
    expect(screen.queryByText('Выполняем проверки содержимого')).toBeNull();
  });

  it('preserves persisted progress for a terminal run', async () => {
    const terminalRun: PushEvaluationResponse = {
      ...cancelled,
      progress: 0.42,
      totalRows: 100_000,
      processedRows: 42_000,
      job: {
        ...cancelled.job!,
        checkpointRowNumber: 128,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(terminalRun);

    renderPage(terminalRun.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    });
    expect(within(rail).getByText('42%')).toBeTruthy();
    expect(within(rail).getByText(
      '42 000 из 100 000 строк обработано',
    )).toBeTruthy();
    expect(Number(within(rail).getByRole('progressbar', {
      name: 'Прогресс промежуточного результата',
    }).getAttribute('aria-valuenow'))).toBeCloseTo(0.42);
    expect(await screen.findByRole('heading', {
      name: 'Строки файла',
    })).toBeTruthy();
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      terminalRun.runId,
      {},
      0,
      10,
      undefined,
      true,
    ));
  });

  it('shows paginated rows while a large run is still processing', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(retryable);
    renderPage(retryable.runId);
    await openRunTab('Строки файла');

    expect(await screen.findByRole('heading', {
      name: 'Строки файла',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      retryable.runId,
      {},
      0,
        10,
        undefined,
        true,
      ));
  });


});
