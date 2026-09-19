import {describe, expect, it} from 'vitest';
import {
  formatProjectDeletionBlockers,
  getProjectDeletionCheckUnavailableNotice,
  getProjectDeletionBlockerNotice,
  getProjectResourceLabel,
} from './projectLabels';

describe('project labels', () => {
  it('uses Russian labels for known usage and deletion codes', () => {
    expect(getProjectResourceLabel('TESTING')).toBe('Тестирование');
    expect(getProjectResourceLabel('ISSUES')).toBe('Задачи');
    expect(getProjectResourceLabel('PUSH_QUALITY')).toBe('Качество push');
    expect(getProjectResourceLabel('AUDIT')).toBe('Аудит');
    expect(getProjectResourceLabel('OTHER')).toBe('Связанные данные');
    expect(getProjectResourceLabel('USAGE_UNAVAILABLE')).toBe('Данные использования недоступны');
    expect(getProjectResourceLabel('DATABASE_CONSTRAINT')).toBe('Ограничение целостности данных');
    expect(getProjectResourceLabel('SAFE_DELETE_UNAVAILABLE')).toBe('Удаление недоступно');
  });

  it('does not expose unknown technical codes', () => {
    expect(getProjectResourceLabel('UNKNOWN_INTERNAL_CODE', 'UNKNOWN_INTERNAL_CODE'))
      .toBe('Связанные данные');
    expect(getProjectResourceLabel('CUSTOM_MODULE', 'Связанные записи')).toBe('Связанные данные');
    expect(formatProjectDeletionBlockers([
      {code: 'DATABASE_CONSTRAINT', label: null, count: 2},
      {code: 'UNKNOWN_INTERNAL_CODE', label: null, count: null},
    ])).toBe('Ограничение целостности данных: 2, Связанные данные');
  });

  it('explains an unavailable usage check without calling the project used', () => {
    expect(getProjectDeletionBlockerNotice([
      {code: 'USAGE_UNAVAILABLE', label: null, count: null},
    ])).toEqual({
      title: 'Удаление не выполнено',
      message: 'Система не смогла надёжно проверить связанные данные. Проект сохранён, чтобы не потерять информацию. Повторите попытку позже.',
    });
  });

  it('explains a failed usage-check request without exposing HTTP details', () => {
    expect(getProjectDeletionCheckUnavailableNotice()).toEqual({
      title: 'Удаление не выполнено',
      message: 'Система не смогла надёжно проверить связанные данные. Проект сохранён, чтобы не потерять информацию. Повторите попытку позже.',
    });
  });

  it('shows the real related data when it blocks deletion', () => {
    expect(getProjectDeletionBlockerNotice([
      {code: 'TESTING', label: null, count: 2},
    ])).toEqual({
      title: 'Нельзя удалить проект',
      message: 'Сначала освободите проект от связанных данных: Тестирование: 2.',
    });
  });

});
