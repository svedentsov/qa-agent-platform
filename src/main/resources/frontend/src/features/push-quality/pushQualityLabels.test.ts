import { describe, expect, it } from 'vitest';
import {
  pushErrorText,
  pushMachineValueLabel,
  pushOperationalGroupLabel,
  pushOperationalMetricLabel,
  pushPreflightErrorLabel,
  pushReasonLabel,
  pushUnitLabel,
} from './pushQualityLabels';

describe('русские подписи Push Quality', () => {
  it('не показывает известные машинные значения как единственное описание', () => {
    expect(pushMachineValueLabel('FULL_RESCORE'))
      .toBe('Полный повторный расчёт');
    expect(pushMachineValueLabel('CLAIM_EXTRACT'))
      .toBe('Извлечение утверждений');
    expect(pushMachineValueLabel('CHART'))
      .toBe('Диаграмма с таблицей');
    expect(pushMachineValueLabel('CONFIGURABLE_EVALUATOR_EXECUTE'))
      .toBe('Настраиваемая проверка');
    expect(pushMachineValueLabel('CUSTOM_EVALUATOR_FAMILY'))
      .toBe('Неизвестное значение (CUSTOM_EVALUATOR_FAMILY)');
    expect(pushMachineValueLabel('NOT_ELIGIBLE'))
      .toBe('Не участвует в расчёте');
    expect(pushMachineValueLabel('UTF16_CODE_UNIT'))
      .toBe('позиции UTF-16');
    expect(pushMachineValueLabel('VERIFIED'))
      .toBe('Подтверждено проверкой');
    expect(pushMachineValueLabel('NORMALIZED_ACCEPTED_TYPED_RESULT'))
      .toBe('Проверенный структурированный результат');
    expect(pushReasonLabel('NO_COMPLETED_SAMPLES'))
      .toBe('Нет завершённых наблюдений для расчёта');
    expect(pushReasonLabel('HISTORICAL_PROMPT_VERSION_UNAVAILABLE'))
      .toContain('текущий шаблон вместо него не показывается');
    expect(pushMachineValueLabel('FUTURE_BACKEND_STATUS'))
      .toBe('Неизвестное значение (FUTURE_BACKEND_STATUS)');
  });

  it('локализует операционные группы, метрики и единицы измерения', () => {
    expect(pushOperationalGroupLabel('THROUGHPUT', 'Throughput'))
      .toBe('Пропускная способность');
    expect(pushOperationalMetricLabel('run_duration', 'Run duration'))
      .toBe('Длительность запуска');
    expect(pushUnitLabel('seconds')).toBe('секунды');
  });

  it('добавляет русское объяснение к английской ошибке и preflight-коду', () => {
    expect(pushErrorText(
      new Error('Request failed'),
      'Не удалось загрузить данные',
    )).toBe(
      'Не удалось загрузить данные. Техническая причина: Request failed',
    );
    expect(pushPreflightErrorLabel(
      'MAPPING_REQUIRED',
      'description',
      'Select description',
    )).toBe('Выберите столбец CSV для поля «текст сообщения»');
  });
});
