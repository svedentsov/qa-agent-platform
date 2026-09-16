import { describe, expect, it, vi } from 'vitest';
import { DiagnosticApiError, DiagnosticResponseError } from './pushEvaluatorDiagnosticApi';
import { createDiagnosticLaunchCommand, DiagnosticContextChangedError, DiagnosticSaveError } from './pushEvaluatorDiagnosticCommand';
import { deferred, diagnosticContext as context, diagnosticId as id, diagnosticRun, diagnosticSource as source } from './pushEvaluatorDiagnosticFixtures.testSupport';

describe('one saved-version diagnostic intent', () => {
  it('coalesces rapid clicks, saves once, then launches only the returned VID', async () => {
    const pending = deferred<string | null>(), save = vi.fn(() => pending.promise), launch = vi.fn().mockResolvedValue(diagnosticRun());
    const command = createDiagnosticLaunchCommand(context, source, { save, launch, canDispatch: () => true, key: 'one' });
    const first = command.run(), second = command.run();
    expect(second).toBe(first); expect(save).toHaveBeenCalledTimes(1); expect(launch).not.toHaveBeenCalled();
    pending.resolve(id(99)); await first;
    expect(launch).toHaveBeenCalledWith({ ...context, evaluatorVersionId: id(99) }, { ...source, referenceVersions: {}, referenceEntries: {} }, 'one');
    await command.run(); expect(save).toHaveBeenCalledTimes(1); expect(launch).toHaveBeenCalledTimes(1);
  });
  it.each([null, '', 'invalid'])('does not dispatch when save returns %s', async saved => {
    const launch = vi.fn(), command = createDiagnosticLaunchCommand(context, source, { save: async () => saved, launch, canDispatch: () => true });
    await expect(command.run()).rejects.toThrow(DiagnosticSaveError); expect(launch).not.toHaveBeenCalled(); expect(command.outcomeUncertain).toBe(false);
  });
  it('retains saved VID, immutable selection and key after an ambiguous response', async () => {
    const save = vi.fn().mockResolvedValue(id(99)), launch = vi.fn().mockRejectedValueOnce(new TypeError('network')).mockResolvedValue(diagnosticRun());
    const mutableContext = { ...context }, mutableSource = { ...source, itemIds: [...source.itemIds] };
    const command = createDiagnosticLaunchCommand(mutableContext, mutableSource, { save, launch, canDispatch: () => true });
    mutableContext.evaluatorVersionId = id(88); mutableSource.itemIds[0] = id(88);
    await expect(command.run()).rejects.toThrow(); expect(command.outcomeUncertain).toBe(true);
    await command.run();
    expect(save).toHaveBeenCalledTimes(1); expect(launch.mock.calls[1]).toEqual(launch.mock.calls[0]);
    expect(launch.mock.calls[0][0].evaluatorVersionId).toBe(id(99)); expect(launch.mock.calls[0][1].itemIds).toEqual(source.itemIds);
    expect(command.outcomeUncertain).toBe(false);
  });
  it.each([new TypeError('network'), new DiagnosticApiError(500), new DiagnosticResponseError()])('keeps unknown acknowledgement locked even after subsequent permission rejection', async error => {
    const launch = vi.fn().mockRejectedValueOnce(error).mockRejectedValueOnce(new DiagnosticApiError(403));
    const command = createDiagnosticLaunchCommand(context, source, { launch, canDispatch: () => true });
    await expect(command.run()).rejects.toThrow(); expect(command.outcomeUncertain).toBe(true);
    await expect(command.run()).rejects.toThrow(); expect(command.outcomeUncertain).toBe(true);
  });
  it.each([new DiagnosticApiError(422), new DiagnosticApiError(503, 'TEST_LAUNCH_DISABLED')])('allows editing after explicit initial pre-admission rejection', async error => {
    const command = createDiagnosticLaunchCommand(context, source, { launch: vi.fn().mockRejectedValue(error), canDispatch: () => true });
    await expect(command.run()).rejects.toThrow(); expect(command.outcomeUncertain).toBe(false);
  });
  it('rechecks context/authority after save and before returning cached metadata', async () => {
    let allowed = true;
    const pending = deferred<string | null>(), launch = vi.fn().mockResolvedValue(diagnosticRun());
    const command = createDiagnosticLaunchCommand(context, source, { save: () => pending.promise, launch, canDispatch: () => allowed });
    const first = command.run(); allowed = false; pending.resolve(id(99));
    await expect(first).rejects.toThrow(DiagnosticContextChangedError); expect(launch).not.toHaveBeenCalled();
    allowed = true; await command.run(); allowed = false;
    await expect(command.run()).rejects.toThrow(DiagnosticContextChangedError); expect(launch).toHaveBeenCalledTimes(1);
  });
});
