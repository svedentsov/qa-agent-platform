import {
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import {
  completed,
  getPushApi,
  mappingRequiredDraft,
  renderPage,
  waitForUploadReady,
} from './PushQualityPage.testHarness';
import { READY_V2_PREFLIGHT } from './pushQualityV2.testFixtures';

const pushApi = getPushApi();

describe('PushQualityPage v2 input states', () => {
  it('stops polling and explains that a legacy run must be recreated', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockRejectedValue(new ApiError(
      410,
      {
        detail: 'Этот запуск создан в устаревшем формате. Создайте новый аудит из CSV с заголовком и текстом push.',
      },
      'Этот запуск создан в устаревшем формате. Создайте новый аудит из CSV с заголовком и текстом push.',
    ));

    renderPage(completed.runId);

    expect(await screen.findByText(/запуск создан в устаревшем формате/))
      .toBeTruthy();
    expect(screen.queryByText('Загружаем запуск проверки…')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Повторить запрос' }))
      .toBeNull();
    expect(screen.getByRole('button', { name: 'Создать новый аудит' }))
      .toBeTruthy();
    expect(pushApi.getPushEvaluationStatus).toHaveBeenCalledTimes(1);
  });

  it('starts after manually mapping only the two required push fields', async () => {
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockResolvedValue(mappingRequiredDraft);
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      [
        'user_id,segment_name,segment_detail,title,description\n'
          + 'recipient-1,Кофе,Покупает кофе,Скидка,Только сегодня',
      ],
      'custom-headers.csv',
      { type: 'text/csv' },
    );
    fireEvent.change(input, { target: { files: [file] } });

    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    const setupPanel = screen.getByRole('tabpanel', {
      name: 'Настройка',
    });
    const previewTable = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    for (const header of [
      'Строка',
      'Заголовок пуша',
      'Текст пуша',
      'Название инсайта',
      'Описание инсайта',
      'Пользователь',
      'user_id',
      'segment_name',
      'segment_detail',
      'title',
      'description',
    ]) {
      expect(within(previewTable).getByRole('columnheader', { name: header }))
        .toBeTruthy();
    }
    expect(getComputedStyle(within(previewTable).getAllByRole('row')[0])
      .gridTemplateColumns)
      .toBe(
        '52px minmax(144px, 1fr) minmax(192px, 1fr) '
        + 'minmax(176px, 1fr) minmax(192px, 1fr) minmax(88px, 1fr) '
        + 'minmax(88px, 1fr) minmax(176px, 1fr) minmax(192px, 1fr) '
        + 'minmax(144px, 1fr) minmax(192px, 1fr)',
    );
    expect((startButton as HTMLButtonElement).disabled).toBe(true);
    expect(within(setupPanel).getByRole('combobox', {
      name: 'Колонка для push_title',
    })).toBeTruthy();
    expect(within(setupPanel).getByRole('combobox', {
      name: 'Колонка для push_text',
    })).toBeTruthy();
    for (const header of ['id', 'insight_title', 'insight_description']) {
      const optionalSelect = within(setupPanel).getByRole('combobox', {
        name: `Колонка для ${header}`,
      }) as HTMLSelectElement;
      expect(optionalSelect.options.item(0)?.textContent)
        .toBe('Не использовать');
    }
    fireEvent.change(within(setupPanel).getByRole('combobox', {
      name: 'Колонка для push_title',
    }), { target: { value: 'title' } });
    fireEvent.change(within(setupPanel).getByRole('combobox', {
      name: 'Колонка для push_text',
    }), { target: { value: 'description' } });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    const mappedPreviewTable = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    expect(within(mappedPreviewTable).queryByRole('columnheader', {
      name: 'title',
    }))
      .toBeNull();
    expect(within(mappedPreviewTable).queryByRole('columnheader', {
      name: 'description',
    })).toBeNull();
    expect(screen.queryByText(/Выберите колонку для заголовка push/))
      .toBeNull();
    expect(screen.queryByText(/Выберите колонку для текста push/))
      .toBeNull();
    fireEvent.click(startButton);
    await waitFor(() => expect(pushApi.startPushEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.startPushEvaluation).toHaveBeenCalledWith(
      expect.objectContaining({ runId: mappingRequiredDraft.runId }),
      expect.objectContaining({
        columnMapping: {
          id: null,
          insightTitle: null,
          insightDescription: null,
          pushTitle: 'title',
          pushText: 'description',
        },
      }),
      expect.any(String),
    );
  });

  it('clears the preflight error after an incomplete insight pair is disabled', async () => {
    const insightPairError = {
      code: 'INSIGHT_PAIR_INCOMPLETE',
      field: 'insight',
      message: 'Map both insight fields or leave both unused',
    };
    vi.mocked(pushApi.uploadPushEvaluationCsv).mockResolvedValue({
      ...mappingRequiredDraft,
      preflight: {
        ...READY_V2_PREFLIGHT,
        status: 'NEEDS_MAPPING',
        headers: ['push_title', 'push_text', 'insight_title'],
        previewRows: [{
          push_title: 'Скидка на кофе',
          push_text: 'Только сегодня',
          insight_title: 'Интерес к кофе',
        }],
        ignoredHeaders: [],
        proposedColumnMapping: {
          id: null,
          insightTitle: 'insight_title',
          insightDescription: null,
          pushTitle: 'push_title',
          pushText: 'push_text',
        },
        errors: [insightPairError],
      },
      preflightErrors: [insightPairError],
    });
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File([
          'push_title,push_text,insight_title\nСкидка,Сегодня,Кофе',
        ], 'partial-insight.csv', { type: 'text/csv' })],
      },
    });

    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    expect((startButton as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(/Для инсайта выберите одновременно название/))
      .toBeTruthy();

    fireEvent.change(screen.getByRole('combobox', {
      name: 'Колонка для insight_title',
    }), { target: { value: '' } });

    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    expect(screen.queryByText(/Для инсайта выберите одновременно название/))
      .toBeNull();
    expect(screen.queryByText(/Ошибка предварительной проверки/))
      .toBeNull();
  });
});
