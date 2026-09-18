export interface PushQualityResizableRailMetrics {
  defaultRailWidth: number;
  minimumRailWidth: number;
  maximumRailWidth: number;
  minimumMainWidth: number;
  resizeHandleWidth: number;
  keyboardStep: number;
}

const FALLBACK_METRICS: PushQualityResizableRailMetrics = {
  defaultRailWidth: 260,
  minimumRailWidth: 260,
  maximumRailWidth: 520,
  minimumMainWidth: 520,
  resizeHandleWidth: 10,
  keyboardStep: 24,
};

const readGlobalLengthInPixels = (
  propertyName: string,
  fallback: number,
): number => {
  if (
    typeof window === 'undefined'
    || typeof document === 'undefined'
    || !document.body
  ) {
    return fallback;
  }

  const probe = document.createElement('span');
  probe.style.position = 'absolute';
  probe.style.display = 'block';
  probe.style.visibility = 'hidden';
  probe.style.pointerEvents = 'none';
  probe.style.width = `var(${propertyName})`;
  probe.style.height = '0';
  document.body.appendChild(probe);
  const measuredWidth = probe.getBoundingClientRect().width;
  probe.remove();

  return measuredWidth > 0 && Number.isFinite(measuredWidth)
    ? Math.round(measuredWidth)
    : fallback;
};

/**
 * Reads the shared rail geometry after CSS has resolved rem/calc values.
 * This keeps keyboard/pointer constraints aligned with the visual layout
 * when the application or browser uses a different scale.
 */
export const readPushQualityResizableRailMetrics = (): PushQualityResizableRailMetrics => ({
  defaultRailWidth: readGlobalLengthInPixels(
    '--push-quality-resizable-rail-default-width',
    FALLBACK_METRICS.defaultRailWidth,
  ),
  minimumRailWidth: readGlobalLengthInPixels(
    '--push-quality-resizable-rail-min-width',
    FALLBACK_METRICS.minimumRailWidth,
  ),
  maximumRailWidth: readGlobalLengthInPixels(
    '--push-quality-resizable-rail-max-width',
    FALLBACK_METRICS.maximumRailWidth,
  ),
  minimumMainWidth: readGlobalLengthInPixels(
    '--push-quality-resizable-main-min-width',
    FALLBACK_METRICS.minimumMainWidth,
  ),
  resizeHandleWidth: readGlobalLengthInPixels(
    '--push-quality-resizable-rail-handle-width',
    FALLBACK_METRICS.resizeHandleWidth,
  ),
  keyboardStep: readGlobalLengthInPixels(
    '--push-quality-resizable-rail-keyboard-step',
    FALLBACK_METRICS.keyboardStep,
  ),
});
