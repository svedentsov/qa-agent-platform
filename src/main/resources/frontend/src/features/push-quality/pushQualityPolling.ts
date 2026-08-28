export const PUSH_QUALITY_ACTIVE_POLL_INTERVAL_MS = 2_000;
export const PUSH_QUALITY_HIDDEN_POLL_INTERVAL_MS = 15_000;

export const subscribeToPushQualityVisibility = (
  onChange: () => void,
): (() => void) => {
  if (typeof document === 'undefined') return () => undefined;
  document.addEventListener('visibilitychange', onChange);
  return () => document.removeEventListener('visibilitychange', onChange);
};

export const currentPushQualityVisibility = (): DocumentVisibilityState => (
  typeof document === 'undefined' ? 'visible' : document.visibilityState
);

export const pushQualityPollInterval = (
  live: boolean,
  visibility: DocumentVisibilityState,
): number | false => {
  if (!live) return false;
  return visibility === 'visible'
    ? PUSH_QUALITY_ACTIVE_POLL_INTERVAL_MS
    : PUSH_QUALITY_HIDDEN_POLL_INTERVAL_MS;
};
