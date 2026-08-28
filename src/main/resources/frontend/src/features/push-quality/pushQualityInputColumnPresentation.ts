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
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle,
    stretch: false,
  },
  pushText: {
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushText,
    stretch: false,
  },
  insightTitle: {
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightTitle,
    stretch: false,
  },
  insightDescription: {
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightDescription,
    stretch: false,
  },
} as const;

export const PUSH_QUALITY_EXTRA_SOURCE_COLUMN_WIDTH =
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle;
