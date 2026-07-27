import { describe, expect, it, vi } from 'vitest';
import { buildTestCaseHeaderActions } from './testCaseHeaderActions';

const callbacks = () => ({
  onClose: vi.fn(),
  onSave: vi.fn(),
  onReview: vi.fn(),
});

describe('buildTestCaseHeaderActions', () => {
  it('exposes a working review trigger for a persisted clean test case', () => {
    const handlers = callbacks();
    const actions = buildTestCaseHeaderActions({
      isCreateMode: false,
      isLoading: false,
      isDirty: false,
      isReviewing: false,
      ...handlers,
    });

    expect(actions.map((action) => action.label)).toEqual([
      'Закрыть',
      'Ревью',
      'Сохранить',
    ]);
    const review = actions.find((action) => action.label === 'Ревью');
    expect(review?.disabled).toBe(false);
    review?.onClick?.();
    expect(handlers.onReview).toHaveBeenCalledOnce();
  });

  it('does not expose review during creation and blocks stale review of dirty state', () => {
    const createActions = buildTestCaseHeaderActions({
      isCreateMode: true,
      isLoading: false,
      isDirty: false,
      isReviewing: false,
      ...callbacks(),
    });
    expect(createActions.map((action) => action.label)).toEqual(['Закрыть', 'Создать']);

    const dirtyActions = buildTestCaseHeaderActions({
      isCreateMode: false,
      isLoading: false,
      isDirty: true,
      isReviewing: false,
      ...callbacks(),
    });
    const review = dirtyActions.find((action) => action.label === 'Ревью');
    expect(review).toMatchObject({
      disabled: true,
      title: 'Сохраните изменения перед ревью',
    });
  });
});
