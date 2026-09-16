import { describe, expect, it } from 'vitest';
import { parseEvaluatorAttemptLineage, selectEvaluatorAttemptMember } from './pushEvaluatorAttemptLineage';

const id = (last: number) => `10000000-0000-4000-8000-${String(last).padStart(12, '0')}`;
const subject = (version: number, row: number) => ({ rowEvaluationId: id(row + 10), rowId: id(row), rowNumber: row,
  evaluatorCode: version === 1 ? 'CHECK_A' : 'CHECK_B', evaluatorVersionId: id(version), itemRef: `${version}:${row}`, sourceState: 'EXPIRED' });
const attempt = () => ({ attemptId: id(100), status: 'COMPLETED', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
  startedAt: '2026-09-07T00:00:00Z', completedAt: '2026-09-07T00:00:01Z',
  members: [{ evaluatorVersionId: id(1) }, { evaluatorVersionId: id(2) }],
  subjects: [subject(1, 3), subject(2, 3), subject(1, 4), subject(2, 4)],
  stageResultId: id(101), rowResultLineageStatus: 'RESULTS_RECORDED', unavailableReason: null });
const parse = (values: unknown[]) => parseEvaluatorAttemptLineage(values, 'CHECK_A', id(1));

describe('persisted exact attempt projection', () => {
  it('preserves one shared attempt and all four exact subjects, strips non-public data', () => {
    const value = attempt();
    const safe = parse([{ ...value, requestText: 'private', subjects: value.subjects.map(s => ({ ...s, contentHash: 'private' })) }]);
    expect(safe).toEqual([value]);
    expect(selectEvaluatorAttemptMember(safe, id(100), '1:4').subject?.rowNumber).toBe(4);
    expect(selectEvaluatorAttemptMember(safe, id(100), '2:3').subject?.evaluatorVersionId).toBe(id(2));
    expect(selectEvaluatorAttemptMember(safe, id(999), '1:4').invalid).toBe(true);
    expect(selectEvaluatorAttemptMember(safe, id(100), 'missing').subject).toBeUndefined();
    expect(selectEvaluatorAttemptMember(safe, '', '1:4').invalid).toBe(true);
    expect(selectEvaluatorAttemptMember(safe, id(100), '').subject).toBeUndefined();
  });
  it('keeps legacy unavailable shape without inventing subjects', () => {
    const value = { ...attempt(), subjects: undefined, stageResultId: undefined,
      rowResultLineageStatus: 'UNAVAILABLE', unavailableReason: 'ROW_RESULT_MEMBERS_NOT_PERSISTED' };
    expect(parse([value])[0]).toMatchObject({ subjects: [], stageResultId: null });
  });
  it.each(['QUEUED', 'RUNNING', 'INVALID_OUTPUT', 'FAILED'])('distinguishes pending/not-produced %s', status => {
    expect(parse([{ ...attempt(), status, stageResultId: null, rowResultLineageStatus: 'SUBJECTS_RECORDED',
      unavailableReason: ['QUEUED', 'RUNNING'].includes(status) ? 'RESULT_PENDING' : 'RESULT_NOT_PRODUCED' }])[0].stageResultId).toBeNull();
  });
  it.each([
    { stageResultId: null }, { unavailableReason: 'RESULT_PENDING' }, { subjects: [] },
    { subjects: [subject(1, 3)] }, { subjects: [subject(1, 3), subject(1, 3), subject(2, 3)] },
    { subjects: [{ ...subject(1, 3), evaluatorCode: 'OTHER_CODE' }, subject(2, 3)] },
    { subjects: [{ ...subject(1, 3), rowNumber: 0 }, subject(2, 3)] },
    { subjects: [{ ...subject(1, 3), itemRef: 'foo/bar' }, subject(2, 3)] },
    { subjects: [{ ...subject(1, 3), evaluatorVersionId: id(9) }, subject(2, 3)] },
    { rowResultLineageStatus: 'UNAVAILABLE' }, { startedAt: 'invalid' },
  ])('rejects inconsistent membership %j', changes => expect(() => parse([{ ...attempt(), ...changes }])).toThrow('EXECUTION_LINEAGE_INVALID'));
  it('rejects duplicate physical attempts', () => expect(() => parse([attempt(), attempt()])).toThrow());
});
