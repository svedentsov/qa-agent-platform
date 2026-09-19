import {describe, expect, it} from 'vitest';
import {ApiError} from '../../api';
import {getProjectApiError} from './projectApi';

describe('project API error contract', () => {
  it('reads the canonical fields/blockers Problem Details members only', () => {
    const validation = getProjectApiError(new ApiError(400, {
      code: 'PROJECT_VALIDATION_FAILED',
      fields: {name: 'Введите название проекта'},
    }));
    expect(validation.fieldErrors).toEqual({name: 'Введите название проекта'});

    const inUse = getProjectApiError(new ApiError(409, {
      code: 'PROJECT_IN_USE',
      blockers: [{code: 'TESTING', label: 'Тестирование', count: 2}],
    }));
    expect(inUse.message).toBe('Проект используется: Тестирование: 2');

    const aliases = getProjectApiError(new ApiError(400, {
      code: 'PROJECT_VALIDATION_FAILED',
      fieldErrors: {name: 'legacy'},
      deletionBlockers: [{code: 'TESTING', label: 'legacy', count: 2}],
    }));
    expect(aliases.fieldErrors).toEqual({});
    expect(aliases.message).toBe('Проверьте поля проекта');
  });
});
