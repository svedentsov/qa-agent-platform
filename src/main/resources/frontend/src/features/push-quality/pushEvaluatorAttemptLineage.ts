import type { PushEvaluatorExecutionAttemptLineageV1 as Attempt,
  PushEvaluatorExecutionAttemptSubjectV1 as Subject } from './pushQualityAuditApiContract.generated';

const invalid = (): never => { throw new Error('EXECUTION_LINEAGE_INVALID'); };
const object = (value: unknown): Record<string, unknown> => value && typeof value === 'object' && !Array.isArray(value)
  ? value as Record<string, unknown> : invalid();
const text = (value: unknown): string => typeof value === 'string' && value.length > 0 ? value : invalid();
const uuid = (value: unknown): string => /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(text(value)) ? value as string : invalid();
const date = (value: unknown): string => Number.isFinite(Date.parse(text(value))) ? value as string : invalid();
const array = (value: unknown): unknown[] => Array.isArray(value) ? value : invalid();
const unique = (values: string[]): boolean => new Set(values).size === values.length;

/** Public allowlist: membership comes from V788, never provider text or the latest row verdict. */
export const parseEvaluatorAttemptLineage = (value: unknown, evaluatorCode: string, evaluatorVersionId: string): Attempt[] => {
  const attempts = array(value).map(raw => {
    const entry = object(raw);
    const members = array(entry.members).map(rawMember => ({ evaluatorVersionId: uuid(object(rawMember).evaluatorVersionId) }));
    const versions = new Set(members.map(member => member.evaluatorVersionId));
    if (!members.length || versions.size !== members.length || !versions.has(evaluatorVersionId)) invalid();
    const state = text(entry.rowResultLineageStatus);
    // Only the old explicitly-unavailable shape may omit the additive fields.
    const subjects: Subject[] = array(entry.subjects ?? (state === 'UNAVAILABLE' ? [] : undefined)).map(rawSubject => {
      const subject = object(rawSubject);
      const code = text(subject.evaluatorCode);
      const version = uuid(subject.evaluatorVersionId);
      const itemRef = text(subject.itemRef);
      const sourceState = text(subject.sourceState);
      if (!/^[A-Z][A-Z0-9_]{2,159}$/.test(code) || !versions.has(version)
        || (version === evaluatorVersionId) !== (code === evaluatorCode)
        || !/^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$/.test(itemRef)
        || !['AVAILABLE', 'EXPIRED', 'DELETED'].includes(sourceState)
        || !Number.isSafeInteger(subject.rowNumber) || Number(subject.rowNumber) < 1) invalid();
      return { rowEvaluationId: uuid(subject.rowEvaluationId), rowId: uuid(subject.rowId),
        rowNumber: subject.rowNumber as number, evaluatorCode: code, evaluatorVersionId: version,
        itemRef, sourceState: sourceState as Subject['sourceState'] };
    });
    const status = text(entry.status);
    const resultId = entry.stageResultId == null ? null : uuid(entry.stageResultId);
    const reason = entry.unavailableReason == null ? null : text(entry.unavailableReason);
    const pending = ['QUEUED', 'RUNNING'].includes(status);
    const consistent = state === 'UNAVAILABLE' ? subjects.length === 0 && resultId === null && reason === 'ROW_RESULT_MEMBERS_NOT_PERSISTED'
      : state === 'SUBJECTS_RECORDED' ? subjects.length > 0 && resultId === null && reason === (pending ? 'RESULT_PENDING' : 'RESULT_NOT_PRODUCED')
        : state === 'RESULTS_RECORDED' && subjects.length > 0 && resultId !== null && reason === null;
    if (!consistent || subjects.length > 8 || !unique(subjects.map(subject => subject.itemRef))
      || !unique(subjects.map(subject => `${subject.rowEvaluationId}:${subject.evaluatorVersionId}`))
      || subjects.length > 0 && new Set(subjects.map(subject => subject.evaluatorVersionId)).size !== versions.size) invalid();
    return { attemptId: uuid(entry.attemptId), status, taskType: text(entry.taskType), startedAt: date(entry.startedAt),
      completedAt: entry.completedAt == null ? null : date(entry.completedAt), members, subjects, stageResultId: resultId,
      rowResultLineageStatus: state as Attempt['rowResultLineageStatus'], unavailableReason: reason as Attempt['unavailableReason'] };
  });
  if (!unique(attempts.map(attempt => attempt.attemptId))) invalid();
  return attempts;
};

/** Both coordinates are required; never fall back to the first member of a shared batch. */
export const selectEvaluatorAttemptMember = (attempts: Attempt[], attemptId: string, memberId: string) => {
  const attempt = attempts.find(value => value.attemptId === attemptId);
  const subject = attempt?.subjects.find(value => value.itemRef === memberId);
  return { attempt, subject, invalid: Boolean(memberId && (!attemptId || !subject)) };
};
