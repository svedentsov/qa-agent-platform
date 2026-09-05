import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as feedbackApi from './pushEvaluatorReviewFeedbackApi';
import { PushEvaluatorReviewComments } from './PushEvaluatorReviewComments';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./pushEvaluatorReviewFeedbackApi', async importOriginal => {
  const actual = await importOriginal<typeof feedbackApi>();
  return {
    ...actual,
    listPushEvaluatorReviewFeedback: vi.fn(),
    createPushEvaluatorReviewFeedback: vi.fn(),
    createPushEvaluatorReviewFeedbackIdempotencyKey: vi.fn(() => 'feedback-key'),
  };
});

const PROJECT_ID = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const VERSION_ID = '151a9b8f-b9e4-4857-8109-183e4079ade5';

const feedbackItem = {
  id: '17fbe003-7912-45e2-a498-b0d93db99842',
  projectId: PROJECT_ID,
  sentiment: 'DISLIKE' as const,
  pushTitle: 'Лёгкий перекус 🍔',
  pushDescription: 'Бургеры и хот-доги к вечеру.',
  reviewerComment: 'Название обещает лёгкий перекус, но содержание тяжёлое.',
  proposedTitle: 'Бургеры к вечеру',
  proposedDescription: null,
  reviewerId: 'reviewer-1',
  reviewerName: 'Ревьювер',
  sourceName: 'pushes_for_review_28_08.xlsx',
  sourceObservedOn: '2026-08-28',
  sourceRowNumber: 2,
  sourceSha256: 'a'.repeat(64),
  sourceOriginalScore: 0,
  supersedesFeedbackId: null,
  evaluatorLinks: [{
    evaluatorCode: 'TOV_PRODUCT_SCENARIO_FIT',
    evaluatorVersionId: VERSION_ID,
  }],
  createdAt: '2026-09-03T10:53:27Z',
};

describe('PushEvaluatorReviewComments', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders durable reviewer feedback with source provenance', async () => {
    vi.mocked(feedbackApi.listPushEvaluatorReviewFeedback).mockResolvedValue({
      items: [feedbackItem],
      nextCursor: null,
    });

    renderPushQualityTest(
      <PushEvaluatorReviewComments
        projectId={PROJECT_ID}
        evaluatorCode="TOV_PRODUCT_SCENARIO_FIT"
        observedEvaluatorVersionId={VERSION_ID}
        canCreate
        active
      />,
    );

    expect(await screen.findByText('Не нравится')).toBeTruthy();
    expect(screen.getByText('Лёгкий перекус 🍔')).toBeTruthy();
    expect(screen.getByText(feedbackItem.reviewerComment)).toBeTruthy();
    expect(screen.getByText(/pushes_for_review_28_08\.xlsx/)).toBeTruthy();
    expect(feedbackApi.listPushEvaluatorReviewFeedback).toHaveBeenCalledWith(
      PROJECT_ID,
      'TOV_PRODUCT_SCENARIO_FIT',
      undefined,
    );
  });

  it('creates a version-linked reviewer comment from the compact form', async () => {
    vi.mocked(feedbackApi.listPushEvaluatorReviewFeedback).mockResolvedValue({
      items: [],
      nextCursor: null,
    });
    vi.mocked(feedbackApi.createPushEvaluatorReviewFeedback).mockResolvedValue(
      feedbackItem,
    );

    renderPushQualityTest(
      <PushEvaluatorReviewComments
        projectId={PROJECT_ID}
        evaluatorCode="TOV_PRODUCT_SCENARIO_FIT"
        observedEvaluatorVersionId={VERSION_ID}
        canCreate
        active
      />,
    );

    await screen.findByText('Комментариев пока нет');
    fireEvent.click(screen.getByRole('button', { name: 'Добавить' }));
    fireEvent.change(screen.getByLabelText(/Заголовок пуша/), {
      target: { value: 'Пример заголовка' },
    });
    fireEvent.change(screen.getByLabelText(/Текст пуша/), {
      target: { value: 'Пример текста' },
    });
    fireEvent.change(screen.getByLabelText(/Комментарий ревьювера/), {
      target: { value: 'Не совпадает обещание и содержание.' },
    });
    fireEvent.submit(screen.getByRole('button', {
      name: 'Сохранить комментарий',
    }).closest('form')!);

    await waitFor(() => expect(
      feedbackApi.createPushEvaluatorReviewFeedback,
    ).toHaveBeenCalledWith(
      PROJECT_ID,
      'TOV_PRODUCT_SCENARIO_FIT',
      expect.objectContaining({
        sentiment: 'DISLIKE',
        pushTitle: 'Пример заголовка',
        pushDescription: 'Пример текста',
        reviewerComment: 'Не совпадает обещание и содержание.',
        observedEvaluatorVersionId: VERSION_ID,
      }),
      'feedback-key',
    ));
    expect(await screen.findByText(
      'Комментарий сохранён и привязан к проверке.',
    )).toBeTruthy();
  });

  it('preserves positive feedback without inventing a reviewer comment', async () => {
    vi.mocked(feedbackApi.listPushEvaluatorReviewFeedback).mockResolvedValue({
      items: [],
      nextCursor: null,
    });
    vi.mocked(feedbackApi.createPushEvaluatorReviewFeedback).mockResolvedValue({
      ...feedbackItem,
      sentiment: 'LIKE',
      reviewerComment: null,
    });

    renderPushQualityTest(
      <PushEvaluatorReviewComments
        projectId={PROJECT_ID}
        evaluatorCode="TOV_PRODUCT_SCENARIO_FIT"
        observedEvaluatorVersionId={VERSION_ID}
        canCreate
        active
      />,
    );

    await screen.findByText('Комментариев пока нет');
    fireEvent.click(screen.getByRole('button', { name: 'Добавить' }));
    fireEvent.change(screen.getByLabelText(/^Статус/), {
      target: { value: 'LIKE' },
    });
    fireEvent.change(screen.getByLabelText(/Заголовок пуша/), {
      target: { value: 'Хороший пример' },
    });
    fireEvent.change(screen.getByLabelText(/Текст пуша/), {
      target: { value: 'Комментарий к нему отсутствовал в источнике.' },
    });
    fireEvent.submit(screen.getByRole('button', {
      name: 'Сохранить комментарий',
    }).closest('form')!);

    await waitFor(() => expect(
      feedbackApi.createPushEvaluatorReviewFeedback,
    ).toHaveBeenCalledWith(
      PROJECT_ID,
      'TOV_PRODUCT_SCENARIO_FIT',
      expect.objectContaining({
        sentiment: 'LIKE',
        reviewerComment: null,
      }),
      'feedback-key',
    ));
  });
});
