import { describe, expect, it } from 'vitest';
import {
  pushProfileErrorMessage,
  pushProfileFormErrors,
  pushProfileFormValidation,
} from './pushProfileModel';
import type { PushProfileForm } from './pushProfileApi';

const form = (): PushProfileForm => ({
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Профиль',
  description: null,
  preset: 'RECOMMENDED',
  allowances: {
    emojiAllowed: true, discountsAllowed: true, freeDeliveryAllowed: true, limitedUrgencyAllowed: false,
  },
  evaluatorBindings: [{
    evaluatorCode: 'TITLE_LENGTH',
    evaluatorVersionId: '00000000-0000-4000-8000-000000000001',
  }],
});

describe('push profile form model', () => {
  it('accepts a profile that pins one exact evaluator version', () => {
    expect(pushProfileFormErrors(form())).toEqual([]);
  });

  it('requires at least one evaluator', () => {
    const source = form();
    source.evaluatorBindings = [];
    expect(pushProfileFormErrors(source)).toEqual([
      'Выберите хотя бы одну проверку.',
    ]);
  });

  it('maps required identity errors back to their controls', () => {
    const source = form();
    source.name = '   ';

    expect(pushProfileFormValidation(source).fieldErrors).toMatchObject({
      name: ['Укажите название профиля.'],
    });
  });

  it('turns profile failure codes into actionable messages', () => {
    const conflict = Object.assign(
      new Error('PROFILE_DRAFT_VERSION_CONFLICT'),
      { status: 412 },
    );

    expect(pushProfileErrorMessage(conflict)).toBe(
      'На сервере уже сохранена более новая версия черновика.',
    );
    expect(pushProfileErrorMessage(new Error('PROFILE_UNKNOWN_FAILURE'))).toBe(
      'Сервер не смог выполнить операцию с профилем. Повторите попытку.',
    );
  });
});
