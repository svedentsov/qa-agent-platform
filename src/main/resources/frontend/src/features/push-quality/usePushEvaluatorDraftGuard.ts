import { useEffect } from 'react';
import { confirmAction } from '../../components/confirmation';
import { useNavigationBlocker } from '../../hooks/useRouter';

/** Tabs and inspectors share one editor; only a change of draft identity loses it. */
export const evaluatorNavigationPreservesDraft = (
  fromPathname: string,
  fromSearch: string,
  target: string,
): boolean => {
  const next = new URL(target, window.location.origin);
  const current = new URLSearchParams(fromSearch);
  return next.origin === window.location.origin
    && next.pathname === fromPathname
    && ['projectId', 'evaluatorVersionId'].every(key => (
      (next.searchParams.get(key) ?? '') === (current.get(key) ?? '')
    ));
};

export const usePushEvaluatorDraftGuard = (
  dirty: boolean,
  onDiscard: () => void,
  isDirty: () => boolean = () => dirty,
) => {
  useNavigationBlocker(async request => {
    if (!isDirty()) return true;
    if (evaluatorNavigationPreservesDraft(request.fromPathname, request.fromSearch, request.target)) return true;
    const allowed = await confirmAction({
      title: 'Уйти без сохранения?',
      message: 'Несохранённые изменения проверки будут потеряны.',
      confirmLabel: 'Уйти без сохранения',
      cancelLabel: 'Продолжить редактирование',
      tone: 'warning',
    });
    if (allowed) onDiscard();
    return allowed;
  }, dirty);

  useEffect(() => {
    if (!dirty) return undefined;
    const warnBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', warnBeforeUnload);
    return () => window.removeEventListener('beforeunload', warnBeforeUnload);
  }, [dirty]);
};
