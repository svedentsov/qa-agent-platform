import type { PushPreflight, PushPreflightError } from './types';

const REQUIRED_HEADERS = [
  'push_title',
  'push_text',
];

const CANONICAL_HEADERS = [
  'id',
  'insight_title',
  'insight_description',
  ...REQUIRED_HEADERS,
];

export const READY_V2_PREFLIGHT: PushPreflight = {
  status: 'READY',
  encoding: 'UTF-8',
  delimiter: ',',
  headers: [...CANONICAL_HEADERS, 'deeplink'],
  totalRows: 1,
  previewRowLimit: 20,
  previewRows: [{
    id: 'customer-42',
    insight_title: 'Интерес к кофе',
    insight_description: 'Покупал кофе дважды за месяц',
    push_title: 'Скидка на кофе',
    push_text: 'Только сегодня',
    deeplink: 'app://coffee',
  }],
  inputSchemaVersion: 'push-candidate-row-v2',
  requiredHeaders: REQUIRED_HEADERS,
  ignoredHeaders: ['deeplink'],
  proposedColumnMapping: {
    id: 'id',
    insightTitle: 'insight_title',
    insightDescription: 'insight_description',
    pushTitle: 'push_title',
    pushText: 'push_text',
  },
  errors: [],
};

export const MAPPING_REQUIRED_ERRORS: PushPreflightError[] = [{
  code: 'MAPPING_REQUIRED',
  field: 'pushTitle',
  message: 'Select a CSV column for pushTitle',
}, {
  code: 'MAPPING_REQUIRED',
  field: 'pushText',
  message: 'Select a CSV column for pushText',
}];

export const MAPPING_REQUIRED_V2_PREFLIGHT: PushPreflight = {
  ...READY_V2_PREFLIGHT,
  status: 'NEEDS_MAPPING',
  headers: [
    'user_id',
    'segment_name',
    'segment_detail',
    'title',
    'description',
  ],
  previewRows: [{
    user_id: 'customer-42',
    segment_name: 'Интерес к кофе',
    segment_detail: 'Покупал кофе дважды за месяц',
    title: 'Скидка',
    description: 'Только сегодня',
  }],
  ignoredHeaders: [
    'user_id',
    'segment_name',
    'segment_detail',
    'title',
    'description',
  ],
  proposedColumnMapping: {
    id: null,
    insightTitle: null,
    insightDescription: null,
    pushTitle: null,
    pushText: null,
  },
  errors: MAPPING_REQUIRED_ERRORS,
};
