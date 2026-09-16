import { DiagnosticApiError, diagnosticSelection, launchDiagnostic, type DiagnosticContext, type DiagnosticRun } from './pushEvaluatorDiagnosticApi';
import { mappingUuid } from './pushEvaluatorMappingApi';
import type { PushEvaluatorDiagnosticLaunchRequestV1 } from './pushQualityAuditApiContract.generated';

export class DiagnosticSaveError extends Error {
  constructor() { super('Версия не сохранена. Проверьте ошибки редактора; пробный запуск не создан.'); }
}
export class DiagnosticContextChangedError extends Error {
  constructor() { super('Проект, версия или права изменились. Запуск не отправлен; проверьте текущий контекст.'); }
}
/** One user intent owns one save and one launch key, including an uncertain network response. */
export function createDiagnosticLaunchCommand(
  context: DiagnosticContext,
  selection: PushEvaluatorDiagnosticLaunchRequestV1,
  options: {
    save?: () => Promise<string | null>;
    canDispatch: (target: DiagnosticContext) => boolean;
    key?: string;
    launch?: typeof launchDiagnostic;
  },
) {
  const original = { ...context }, body = diagnosticSelection(selection);
  const key = options.key ?? 'evaluator-test-' + crypto.randomUUID();
  let savedVersionId: string | null = null;
  let completed: DiagnosticRun | null = null;
  let flight: Promise<DiagnosticRun> | null = null;
  let outcomeUncertain = false;
  const target = () => ({ ...original, evaluatorVersionId: savedVersionId ?? original.evaluatorVersionId });
  const execute = async () => {
    if (!options.canDispatch(target())) throw new DiagnosticContextChangedError();
    if (completed) return completed;
    if (options.save && !savedVersionId) {
      const saved = await options.save();
      if (!saved || !mappingUuid(saved)) throw new DiagnosticSaveError();
      savedVersionId = saved;
    }
    if (!options.canDispatch(target())) throw new DiagnosticContextChangedError();
    const previouslyUncertain = outcomeUncertain;
    outcomeUncertain = true;
    try {
      completed = await (options.launch ?? launchDiagnostic)(target(), body, key);
      outcomeUncertain = false;
    } catch (error) {
      // Only explicit pre-admission rejections permit abandoning this command.
      // A timeout, incompatible acknowledgement or generic 5xx may hide a committed job.
      if (!previouslyUncertain && error instanceof DiagnosticApiError && ([400, 401, 403, 404, 412, 422].includes(error.status)
        || error.code === 'TEST_LAUNCH_DISABLED' || error.code === 'TEST_WORKER_DISABLED')) outcomeUncertain = false;
      throw error;
    }
    return completed;
  };
  return {
    get target() { return target(); },
    get savedVersionId() { return savedVersionId; },
    get outcomeUncertain() { return outcomeUncertain; },
    run(): Promise<DiagnosticRun> {
      if (!flight) flight = execute().finally(() => { flight = null; });
      return flight;
    },
  };
}
