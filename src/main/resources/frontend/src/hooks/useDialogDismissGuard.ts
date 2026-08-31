import { useCallback, useRef } from 'react';

export type DialogDismissReason = 'escape' | 'backdrop' | 'close-button';

export type DialogBeforeClose = (
  reason: DialogDismissReason,
) => boolean | Promise<boolean>;

interface UseDialogDismissGuardOptions {
  onClose: () => void;
  beforeClose?: DialogBeforeClose;
}

/**
 * Routes accidental dialog dismissals through one optional dirty-form guard.
 * Explicit save/cancel actions may still call the owner's onClose directly.
 */
export const useDialogDismissGuard = ({
  onClose,
  beforeClose,
}: UseDialogDismissGuardOptions) => {
  const pendingRef = useRef(false);

  return useCallback((reason: DialogDismissReason) => {
    if (pendingRef.current) return;

    if (!beforeClose) {
      onClose();
      return;
    }

    let decision: boolean | Promise<boolean>;
    try {
      decision = beforeClose(reason);
    } catch {
      return;
    }

    if (typeof decision === 'boolean') {
      if (decision) onClose();
      return;
    }

    pendingRef.current = true;
    void decision
      .then((allowed) => {
        if (allowed) onClose();
      })
      .catch(() => undefined)
      .finally(() => {
        pendingRef.current = false;
      });
  }, [beforeClose, onClose]);
};
