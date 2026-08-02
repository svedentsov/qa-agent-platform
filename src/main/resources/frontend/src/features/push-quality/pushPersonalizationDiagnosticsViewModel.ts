import type {
  PushBanditReadiness,
  PushIncrementalLiftReport,
  PushShuffleTestReport,
} from './types';
import {
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';

export type PushPersonalizationDiagnosticViewModel = {
  detail: string;
  status: string;
  title: string;
};

export const banditReadinessViewModel = (
  report: PushBanditReadiness,
): PushPersonalizationDiagnosticViewModel => ({
  title: 'Готовность контекстного бандита',
  status: pushMachineValueLabel(report.status),
  detail: report.blockerCodes.length === 0
    ? 'Блокирующих причин нет'
    : report.blockerCodes
      .map((code) => `${pushReasonLabel(code)} (${code})`)
      .join('; '),
});

export const shuffleTestViewModel = (
  report: PushShuffleTestReport,
): PushPersonalizationDiagnosticViewModel => ({
  title: 'Перестановочный тест',
  status: pushMachineValueLabel(report.status),
  detail: `Размер выборки: ${report.sampleSize.toLocaleString('ru-RU')}`
    + ` · p-значение: ${report.pValue.toLocaleString('ru-RU')}`,
});

export const incrementalLiftViewModel = (
  report: PushIncrementalLiftReport,
): PushPersonalizationDiagnosticViewModel => ({
  title: 'Инкрементальный эффект',
  status: pushMachineValueLabel(report.status),
  detail: `Контрольный вариант: ${report.controlArmCode ?? 'не определён'}`,
});
