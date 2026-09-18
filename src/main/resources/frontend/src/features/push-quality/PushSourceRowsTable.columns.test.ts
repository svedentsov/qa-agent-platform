import { describe, expect, it } from 'vitest';

import { SOURCE_ROW_COLUMNS } from './PushSourceRowsTable';

describe('PushSourceRowsTable default columns', () => {
  it('starts with the product content and audit fields in the requested order', () => {
    expect(SOURCE_ROW_COLUMNS.slice(0, 11).map(column => column.label)).toEqual([
      '',
      'Строка',
      'Заголовок пуша',
      'Текст пуша',
      'Название инсайта',
      'Описание инсайта',
      'Пользователь',
      'Оценка',
      'Токены',
      'Время',
      'Статус',
    ]);
    expect(SOURCE_ROW_COLUMNS[1]?.settingsLabel).toBe('Номер строки');
    expect(SOURCE_ROW_COLUMNS.map(column => column.order)).toEqual(
      SOURCE_ROW_COLUMNS.map((_, index) => index),
    );
    expect(SOURCE_ROW_COLUMNS.find(column => column.key === 'rowNumber'))
      .toMatchObject({
        width: '52px',
        stretch: false,
        hideSortIcon: true,
      });
    for (const key of [
      'tokens',
      'duration',
      'insightTitle',
      'insightDescription',
    ]) {
      expect(SOURCE_ROW_COLUMNS.find(column => column.key === key)?.visible)
        .toBe(false);
    }
  });
});
