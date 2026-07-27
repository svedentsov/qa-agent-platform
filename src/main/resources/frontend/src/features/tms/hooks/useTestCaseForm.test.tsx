import { act, renderHook, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  Priority,
  TestCase,
  TestCaseStatus,
  TestCaseType,
} from '../types';
import { useTestCaseForm } from './useTestCaseForm';

const testCase = (overrides: Partial<TestCase> = {}): TestCase => ({
  id: '2fff2e9a-6d68-45b6-b004-179406d063d3',
  projectId: '25f2ff16-4aa4-43e3-83fc-a9ed894becdc',
  sourceId: '',
  title: 'Восстановление после перезагрузки',
  type: TestCaseType.POSITIVE,
  priority: Priority.LOW,
  status: TestCaseStatus.DRAFT,
  steps: [{ action: 'Reload', testData: '', expectedResult: 'Resumed' }],
  expectedResult: 'Один terminal result',
  createdBy: 'owner',
  createdAt: '2026-07-26T21:02:16Z',
  updatedAt: '2026-07-26T21:02:16Z',
  ...overrides,
});

describe('useTestCaseForm server synchronization', () => {
  it('applies a refetched review status to a clean form with the same test-case id', async () => {
    const { result, rerender } = renderHook(
      ({ value }) => useTestCaseForm(value),
      { initialProps: { value: testCase() } },
    );

    expect(result.current.formData.status).toBe(TestCaseStatus.DRAFT);

    rerender({
      value: testCase({
        status: TestCaseStatus.ACTIVE,
        updatedAt: '2026-07-26T21:11:46Z',
      }),
    });

    await waitFor(() => {
      expect(result.current.formData.status).toBe(TestCaseStatus.ACTIVE);
    });
    expect(result.current.isDirty).toBe(false);
  });

  it('preserves local edits when the same test case changes remotely', async () => {
    const { result, rerender } = renderHook(
      ({ value }) => useTestCaseForm(value),
      { initialProps: { value: testCase() } },
    );

    act(() => {
      result.current.handleChange('title', 'Локальный несохранённый заголовок');
    });

    rerender({
      value: testCase({
        title: 'Серверный заголовок',
        status: TestCaseStatus.ACTIVE,
        updatedAt: '2026-07-26T21:11:46Z',
      }),
    });

    await waitFor(() => {
      expect(result.current.formData.title).toBe('Локальный несохранённый заголовок');
    });
    expect(result.current.formData.status).toBe(TestCaseStatus.DRAFT);
    expect(result.current.isDirty).toBe(true);
  });
});
