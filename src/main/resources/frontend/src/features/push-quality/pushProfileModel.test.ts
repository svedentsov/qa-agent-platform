import { describe, expect, it } from 'vitest';
import {
  pushProfileFormErrors,
} from './pushProfileModel';
import type { PushProfileForm } from './pushProfileApi';

const form = (): PushProfileForm => ({
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Профиль',
  description: null,
  preset: 'RECOMMENDED',
  scope: {
    campaignTypes: ['PROMO'], locales: ['ru-RU'], platforms: ['ANDROID'], providers: ['FCM'],
  },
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

  it('requires an exact evaluator version without interpreting an evaluator family', () => {
    const source = form();
    source.evaluatorBindings = [];
    expect(pushProfileFormErrors(source)).toEqual([
      'Выберите хотя бы одну проверку и её точную версию.',
    ]);
  });
});
