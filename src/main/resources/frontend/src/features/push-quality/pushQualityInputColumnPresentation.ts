export const PUSH_QUALITY_INPUT_COLUMN_WIDTHS = {
  rowNumber: '52px',
  pushTitle: '144px',
  pushText: '192px',
  insightTitle: '176px',
  insightDescription: '192px',
  recipient: '88px',
} as const;

export const PUSH_QUALITY_CONTENT_COLUMN_PRESETS = {
  pushTitle: {
    width: 'minmax(240px, max-content)',
    stretch: false,
  },
  pushText: {
    width: 'minmax(240px, 1fr)',
    stretch: true,
  },
  insightTitle: {
    width: 'minmax(240px, max-content)',
    stretch: false,
  },
  insightDescription: {
    width: 'minmax(240px, 1fr)',
    stretch: true,
  },
} as const;

export const PUSH_QUALITY_EXTRA_SOURCE_COLUMN_WIDTH =
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle;
