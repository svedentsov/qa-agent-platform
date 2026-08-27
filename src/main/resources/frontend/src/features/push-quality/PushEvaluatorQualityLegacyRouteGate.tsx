import React, { useEffect, useMemo, useRef } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushFeedbackBanner, PushPageState } from './PushQualityPlatformUi';
import {
  emitPushEvaluatorQualityRouteTelemetry,
  migratePushEvaluatorQualityLegacyRoute,
  type PushEvaluatorQualityLegacyRouteId,
} from './pushEvaluatorQualityRouteManifest';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';

export interface PushEvaluatorQualityLegacyRouteGateProps {
  routeId: PushEvaluatorQualityLegacyRouteId;
  children: React.ReactNode;
}

const parityBlockedMessage = (routeId: PushEvaluatorQualityLegacyRouteId): string => {
  if (routeId === 'dynamics') {
    return 'Автоматический переход для Dynamics не включён: канонические Matrix/detail ещё не поддерживают group/family lanes и delta semantics этого dashboard.';
  }
  if (routeId === 'stability') {
    return 'Автоматический переход для Stability не включён без точного evaluator и comparison context.';
  }
  return `Автоматический переход для ${routeId} пока не включён: целевой workflow не достиг полной query parity.`;
};

export const PushEvaluatorQualityLegacyRouteGate: React.FC<
PushEvaluatorQualityLegacyRouteGateProps
> = ({ routeId, children }) => {
  const { pathname, replace, search } = useRouter();
  const user = useUserStore(state => state.user);
  const { runtime, isResolving } = usePushEvaluatorQualityRuntime(user, search);
  const migration = useMemo(
    () => migratePushEvaluatorQualityLegacyRoute(pathname, search),
    [pathname, search],
  );
  const viewed = useRef(false);
  const redirect = runtime.capabilities?.canonicalRoutesEnabled === true
    && migration?.parity === 'PARITY_READY'
    && Boolean(migration.targetUrl);

  useEffect(() => {
    if (!migration || viewed.current) return;
    viewed.current = true;
    emitPushEvaluatorQualityRouteTelemetry('legacy-view', migration);
  }, [migration]);

  useEffect(() => {
    if (!migration || isResolving) return;
    if (redirect && migration.targetUrl) {
      emitPushEvaluatorQualityRouteTelemetry('redirect', migration);
      replace(migration.targetUrl);
    } else if (runtime.capabilities?.canonicalRoutesEnabled
      && migration.parity !== 'PARITY_READY') {
      emitPushEvaluatorQualityRouteTelemetry('parity-blocked', migration);
    }
  }, [isResolving, migration, redirect, replace, runtime.capabilities]);

  if (redirect) {
    return <PushPageState kind="loading" title="Открываем канонический evaluator quality workflow" />;
  }

  return (
    <>
      {migration && runtime.earlyUiEnabled && (
        <PushFeedbackBanner intent="warning" title="Этот dashboard переводится в evaluator quality">
          {migration.targetUrl ? (
            <>
              Контекст совместимых фильтров сохранится.{' '}
              <a href={migration.targetUrl}>Открыть каноническую страницу</a>.
            </>
          ) : (
            <>{parityBlockedMessage(routeId)}</>
          )}
        </PushFeedbackBanner>
      )}
      {children}
    </>
  );
};

export default PushEvaluatorQualityLegacyRouteGate;
