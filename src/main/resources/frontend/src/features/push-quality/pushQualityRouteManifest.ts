import {type ComponentType, lazy, type LazyExoticComponent} from 'react';
import {loadRouteModuleWithRecovery} from '../../routing/routeModuleRecovery';
import {matchPushQualityRunRoute} from './pushQualityRunRoute';
import {matchPushQualityRowNextRoute} from './pushQualityRowNextRoute';
import {matchPushQualityTriageRoute} from './pushQualityTriageRoute';

type RoutePageProps = Record<string, unknown>;
type RoutePage = LazyExoticComponent<ComponentType<any>>;

const lazyPushQualityPage = <Module extends object, ExportName extends keyof Module>(
    load: () => Promise<Module>,
    exportName: ExportName,
): LazyExoticComponent<Extract<Module[ExportName], ComponentType<any>>> => lazy(async () => {
    const loadedModule = await loadRouteModuleWithRecovery(load);
    const page = loadedModule[exportName] as Extract<Module[ExportName], ComponentType<any>>;
    if (!page) {
        throw new Error(`Push Quality route module does not export ${String(exportName)}`);
    }
    return {default: page};
});

export type PushQualityFeatureRouteId =
    | 'profiles'
    | 'evaluators'
    | 'templates'
    | 'operations'
    | 'overview'
    | 'control-room'
    | 'investigation'
    | 'calendar'
    | 'regressions'
    | 'coverage'
    | 'check-matrix'
    | 'related-issues'
    | 'audits'
    | 'personalization'
    | 'references'
    | 'dictionaries'
    | 'root'
    | 'run'
    | 'triage'
    | 'row-next'
    | 'evaluator-detail';

export type PushQualityFeatureRoute = {
    id: PushQualityFeatureRouteId;
    Page: RoutePage;
    props: RoutePageProps;
};

type StaticRouteDefinition = {
    id: PushQualityFeatureRouteId;
    path: string;
    Page: RoutePage;
};

const root = '/ai-agent-testing/push-quality';

const staticRoutes: readonly StaticRouteDefinition[] = [
    {
        id: 'profiles',
        path: `${root}/profiles`,
        Page: lazyPushQualityPage(() => import('./PushProfileBuilderPage'), 'PushProfileBuilderPage')
    },
    {
        id: 'evaluators',
        path: `${root}/evaluators`,
        Page: lazyPushQualityPage(() => import('./PushEvaluatorLibraryPage'), 'PushEvaluatorLibraryPage')
    },
    {
        id: 'templates',
        path: `${root}/templates`,
        Page: lazyPushQualityPage(() => import('./PushEvaluatorLibraryPage'), 'PushEvaluatorLibraryPage')
    },
    {
        id: 'operations',
        path: `${root}/operations`,
        Page: lazyPushQualityPage(() => import('./PushOperationalDashboardPage'), 'PushOperationalDashboardPage')
    },
    {
        id: 'overview',
        path: `${root}/overview`,
        Page: lazyPushQualityPage(() => import('./PushOperationsOverviewPage'), 'PushOperationsOverviewPage')
    },
    {
        id: 'control-room',
        path: `${root}/control-room`,
        Page: lazyPushQualityPage(() => import('./PushQualityControlRoomPage'), 'PushQualityControlRoomPage')
    },
    {
        id: 'investigation',
        path: `${root}/investigation`,
        Page: lazyPushQualityPage(() => import('./PushQualityInvestigationPage'), 'PushQualityInvestigationPage')
    },
    {
        id: 'calendar',
        path: `${root}/calendar`,
        Page: lazyPushQualityPage(() => import('./PushQualityCalendarPage'), 'PushQualityCalendarPage')
    },
    {
        id: 'regressions',
        path: `${root}/regressions`,
        Page: lazyPushQualityPage(() => import('./PushQualityRegressionPage'), 'PushQualityRegressionPage')
    },
    {
        id: 'coverage',
        path: `${root}/coverage`,
        Page: lazyPushQualityPage(() => import('./PushCoverageDebuggerPage'), 'PushCoverageDebuggerPage')
    },
    {
        id: 'check-matrix',
        path: `${root}/check-matrix`,
        Page: lazyPushQualityPage(() => import('./PushCheckRunMatrixPage'), 'PushCheckRunMatrixPage')
    },
    {
        id: 'related-issues',
        path: `${root}/related-issues`,
        Page: lazyPushQualityPage(() => import('./PushProblemAssociationsPage'), 'PushProblemAssociationsPage')
    },
    {
        id: 'audits',
        path: `${root}/audits`,
        Page: lazyPushQualityPage(() => import('./PushQualityPage'), 'PushQualityPage')
    },
    {
        id: 'personalization',
        path: `${root}/personalization`,
        Page: lazyPushQualityPage(() => import('./PushPersonalizationLabPage'), 'PushPersonalizationLabPage')
    },
    {
        id: 'references',
        path: `${root}/references`,
        Page: lazyPushQualityPage(() => import('./PushReferenceSnapshotsPage'), 'PushReferenceSnapshotsPage')
    },
    {
        id: 'dictionaries',
        path: `${root}/dictionaries`,
        Page: lazyPushQualityPage(() => import('./PushDictionariesPage'), 'PushDictionariesPage')
    },
    {
        id: 'root',
        path: root,
        Page: lazyPushQualityPage(() => import('./PushOperationsOverviewPage'), 'PushOperationsOverviewPage')
    },
];

const dynamicPages = {
    run: lazyPushQualityPage(() => import('./PushQualityPage'), 'PushQualityPage'),
    triage: lazyPushQualityPage(() => import('./PushAuditTriagePage'), 'PushAuditTriagePage'),
    rowNext: lazyPushQualityPage(() => import('./PushQualityRowNextPage'), 'PushQualityRowNextPage'),
    evaluatorDetail: lazyPushQualityPage(() => import('./PushEvaluatorDetailPage'), 'PushEvaluatorDetailPage'),
};

const excludedStaticRoutePaths = [
    `${root}/datasets`,
    `${root}/annotation-batches`,
    `${root}/health`,
    `${root}/dynamics`,
    `${root}/efficiency`,
    `${root}/stability`,
    `${root}/transitions`,
] as const;

const normalizeRoutePath = (path: string) => (path.endsWith('/') ? path.slice(0, -1) : path);

const routeMatches = (pathname: string, routePath: string) => {
    const normalizedRoutePath = normalizeRoutePath(routePath);
    return pathname === normalizedRoutePath || pathname.startsWith(`${normalizedRoutePath}/`);
};

const isEvaluatorQualityComparisonPath = (pathname: string) => (
    /^\/ai-agent-testing\/push-quality\/evaluators\/[^/]+\/quality-comparisons\/[^/]+$/.test(pathname)
);

const isAnnotationBatchItemPath = (pathname: string) => (
    /^\/ai-agent-testing\/push-quality\/annotation-batches\/[^/]+$/.test(pathname)
);

const excludedDynamicRoutePaths = (pathname: string) => (
    isEvaluatorQualityComparisonPath(pathname) || isAnnotationBatchItemPath(pathname)
);

const route = (
    id: PushQualityFeatureRouteId,
    Page: RoutePage,
    props: RoutePageProps = {},
): PushQualityFeatureRoute => ({id, Page, props});

/**
 * Resolves only the audit/profile/evaluator/library Push Quality surface. The
 * dataset and legacy evaluatorquality registrations remain owned by the host.
 */
export const matchPushQualityFeatureRoute = (
    pathname: string,
): PushQualityFeatureRoute | null => {
    if (!routeMatches(pathname, root)) return null;
    if (excludedStaticRoutePaths.some((path) => routeMatches(pathname, path))) return null;
    if (excludedDynamicRoutePaths(pathname)) return null;

    const triage = matchPushQualityTriageRoute(pathname);
    if (triage) return route('triage', dynamicPages.triage, {runId: triage.runId});

    const rowNext = matchPushQualityRowNextRoute(pathname);
    if (rowNext) {
        return route('row-next', dynamicPages.rowNext, {
            runId: rowNext.runId,
            rowId: rowNext.rowId,
            rowEvaluationId: rowNext.rowEvaluationId,
        });
    }

    const evaluatorDetail = pathname.match(/^\/ai-agent-testing\/push-quality\/evaluators\/([^/]+)$/);
    if (evaluatorDetail) {
        return route('evaluator-detail', dynamicPages.evaluatorDetail, {
            evaluatorCode: decodeURIComponent(evaluatorDetail[1]),
        });
    }

    const staticRoute = [...staticRoutes]
        .sort((left, right) => normalizeRoutePath(right.path).length - normalizeRoutePath(left.path).length)
        .find(({path}) => routeMatches(pathname, path));
    if (staticRoute && staticRoute.id !== 'root') return route(staticRoute.id, staticRoute.Page);

    const run = matchPushQualityRunRoute(pathname);
    if (run) return route('run', dynamicPages.run, {initialRunId: run.runId});

    const rootRoute = staticRoutes.find(({id}) => id === 'root')!;
    return route('root', rootRoute.Page);
};

export const PUSH_QUALITY_FEATURE_ROOT = root;

export const PUSH_QUALITY_FEATURE_STATIC_ROUTE_IDS: readonly PushQualityFeatureRouteId[] = (
    staticRoutes.map(({id}) => id)
);
