import { describe, expect, it } from 'vitest';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushErrorText,
  pushEvaluatorLifecycleLabel,
  pushMachineValueLabel,
  pushOperationalGroupLabel,
  pushOperationalMetricLabel,
  pushPreflightErrorLabel,
  pushReasonLabel,
  pushUnitLabel,
} from './pushQualityLabels';

describe('русские подписи Push Quality', () => {
  it('задаёт единый словарь названий содержательных колонок', () => {
    expect(PUSH_QUALITY_COLUMN_LABELS).toEqual({
      pushTitle: 'Заголовок пуша',
      pushText: 'Текст пуша',
      insightTitle: 'Название инсайта',
      insightDescription: 'Описание инсайта',
      evaluatorName: 'Название проверки',
      evaluatorDescription: 'Описание проверки',
      scoreRationale: 'Обоснование оценки',
    });
  });

  it('использует предметные подписи состояний глобальной проверки', () => {
    expect(pushEvaluatorLifecycleLabel('ACTIVE')).toBe('Активна');
    expect(pushEvaluatorLifecycleLabel('DRAFT')).toBe('Черновик');
    expect(pushEvaluatorLifecycleLabel('ARCHIVED')).toBe('В архиве');
    expect(pushEvaluatorLifecycleLabel('FUTURE_STATE'))
      .toBe('Неизвестное состояние (FUTURE_STATE)');
  });

  it('не показывает известные машинные значения как единственное описание', () => {
    expect(pushMachineValueLabel('FULL_RESCORE'))
      .toBe('Полный повторный расчёт');
    expect(pushMachineValueLabel('CLAIM_EXTRACT'))
      .toBe('Извлечение утверждений');
    expect(pushMachineValueLabel('CHART'))
      .toBe('Диаграмма с таблицей');
    expect(pushMachineValueLabel('CONFIGURABLE_EVALUATOR_EXECUTE'))
      .toBe('Настраиваемая проверка');
    expect(pushMachineValueLabel('PERSONALIZATION'))
      .toBe('Персонализация');
    expect(pushMachineValueLabel('PRIVACY'))
      .toBe('Конфиденциальность');
    expect(pushMachineValueLabel('INSIGHT_QUALITY'))
      .toBe('Качество инсайта');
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

  it('переводит известную техническую ошибку и сохраняет неизвестную как подробность', () => {
    expect(pushErrorText(
      new Error('Request failed'),
      'Не удалось загрузить данные',
    )).toBe(
      'Не удалось загрузить данные. Сервер или сеть временно недоступны.',
    );
    expect(pushErrorText(
      Object.assign(new Error('opaque'), { status: 403 }),
      'Не удалось открыть данные',
    )).toBe('Не удалось открыть данные. Недостаточно прав для этого действия.');
    expect(pushErrorText(
      new Error('EXECUTION_IDENTITY_MISMATCH'),
      'Не удалось открыть запуск',
    )).toBe('Не удалось открыть запуск. Сервер вернул данные другого контекста. Обновите выбранные данные.');
    expect(pushErrorText(
      new Error('UNRECOGNIZED_TECHNICAL_REASON'),
      'Не удалось загрузить данные',
    )).toBe('Не удалось загрузить данные. Техническая причина: UNRECOGNIZED_TECHNICAL_REASON');
    expect(pushErrorText(
      new Error('CSV_REQUIRED_VALUE'),
      'Не удалось выполнить запрос',
    )).toBe(
      'Не удалось выполнить запрос. В одной из записей CSV пустое обязательное поле («Заголовок пуша» или «Текст пуша»). Исправьте CSV и загрузите его снова.',
    );
  });

  it('локализует ошибки предварительной проверки', () => {
    expect(pushPreflightErrorLabel(
      'MAPPING_REQUIRED',
      'pushText',
      'Select description',
    )).toBe('Выберите колонку для текста push.');
    expect(pushPreflightErrorLabel(
      'INSIGHT_PAIR_INCOMPLETE',
      'insight',
      'Map both insight fields or leave both unused',
    )).toContain('выберите одновременно название и описание');
  });
});
