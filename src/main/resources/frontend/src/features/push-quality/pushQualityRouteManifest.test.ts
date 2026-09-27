import {QueryClient} from '@tanstack/react-query';
import {describe, expect, it, vi} from 'vitest';
import {matchPushQualityFeatureRoute, PUSH_QUALITY_FEATURE_STATIC_ROUTE_IDS,} from './pushQualityRouteManifest';
import {
    createPushQualityHostAdapter,
    type PushQualityAuth,
    type PushQualityTransport,
} from './platform/PushQualityHost';

const root = '/ai-agent-testing/push-quality';

describe('Push Quality route manifest', () => {
    it.each([
        ['profiles', `${root}/profiles`],
        ['evaluators', `${root}/evaluators`],
        ['templates', `${root}/templates`],
        ['operations', `${root}/operations`],
        ['overview', `${root}/overview`],
        ['control-room', `${root}/control-room`],
        ['investigation', `${root}/investigation`],
        ['calendar', `${root}/calendar`],
        ['regressions', `${root}/regressions`],
        ['coverage', `${root}/coverage`],
        ['check-matrix', `${root}/check-matrix`],
        ['related-issues', `${root}/related-issues`],
        ['audits', `${root}/audits`],
        ['personalization', `${root}/personalization`],
        ['references', `${root}/references`],
        ['dictionaries', `${root}/dictionaries`],
    ] as const)('owns the existing %s static route', (id, pathname) => {
        expect(matchPushQualityFeatureRoute(pathname)?.id).toBe(id);
    });

    it('keeps the static manifest inventory aligned with the routes it resolves', () => {
        const resolvedIds = [
            'profiles', 'evaluators', 'templates', 'operations', 'overview', 'control-room',
            'investigation', 'calendar', 'regressions', 'coverage', 'check-matrix',
            'related-issues', 'audits', 'personalization', 'references', 'dictionaries', 'root',
        ];
        expect([...PUSH_QUALITY_FEATURE_STATIC_ROUTE_IDS]).toEqual(resolvedIds);
        expect(matchPushQualityFeatureRoute(root)?.id).toBe('root');
        expect(matchPushQualityFeatureRoute(`${root}/unclassified/deeper/path`)?.id).toBe('root');
    });

    it('routes existing dynamic audit and evaluator URLs with their original page props', () => {
        expect(matchPushQualityFeatureRoute(`${root}/run-42`)).toMatchObject({
            id: 'run',
            props: {initialRunId: 'run-42'},
        });
        expect(matchPushQualityFeatureRoute(`${root}/run-42/triage`)).toMatchObject({
            id: 'triage',
            props: {runId: 'run-42'},
        });
        expect(matchPushQualityFeatureRoute(`${root}/run-42/rows/row-9/next/evaluations/eval-3`)).toMatchObject({
            id: 'row-next',
            props: {runId: 'run-42', rowId: 'row-9', rowEvaluationId: 'eval-3'},
        });
        expect(matchPushQualityFeatureRoute(`${root}/evaluators/evaluator-7`)).toMatchObject({
            id: 'evaluator-detail',
            props: {evaluatorCode: 'evaluator-7'},
        });
    });

    it.each([
        `${root}/datasets`,
        `${root}/datasets/import`,
        `${root}/annotation-batches`,
        `${root}/annotation-batches/batch-2`,
        `${root}/evaluators/evaluator-7/quality-comparisons/comparison-1`,
        `${root}/health`,
        `${root}/dynamics`,
        `${root}/efficiency`,
        `${root}/stability`,
        `${root}/transitions`,
        '/chat',
    ])('does not claim host-owned or out-of-feature route %s', (pathname) => {
        expect(matchPushQualityFeatureRoute(pathname)).toBeNull();
    });
});

describe('PushQualityHost adapter contract', () => {
    it('passes platform services through once and exposes only safe auth fields', () => {
        const navigate = vi.fn();
        const replace = vi.fn();
        const registerNavigationBlocker = vi.fn(() => vi.fn());
        const queryClient = new QueryClient();
        const transport: PushQualityTransport = {
            json: vi.fn(),
            raw: vi.fn(),
        };
        const auth = {
            status: 'authenticated',
            isAuthenticated: true,
            user: {
                id: 'user-9',
                name: 'Review User',
                roles: ['REVIEWER'],
                permissions: ['PUSH_QUALITY_READ'],
                sessionToken: 'excluded-by-adapter',
            },
        } as unknown as PushQualityAuth;

        const host = createPushQualityHostAdapter({
            router: {
                pathname: `${root}/audits`,
                search: '?projectId=project-4&tab=history',
                hash: '#run-evidence',
                navigate,
                replace,
                registerNavigationBlocker,
            },
            queryClient,
            auth,
            projectScope: {projectId: 'project-4', source: 'url'},
            transport,
        });

        expect(host.queryClient).toBe(queryClient);
        expect(host.transport).toBe(transport);
        expect(host.router).toMatchObject({
            pathname: `${root}/audits`,
            search: '?projectId=project-4&tab=history',
            hash: '#run-evidence',
        });
        expect(host.router.navigate).toBe(navigate);
        expect(host.router.replace).toBe(replace);
        expect(host.router.registerNavigationBlocker).toBe(registerNavigationBlocker);
        host.router.navigate(`${root}/evaluators/evaluator-7?projectId=project-4#profile`);
        expect(navigate).toHaveBeenCalledWith(`${root}/evaluators/evaluator-7?projectId=project-4#profile`);
        expect(host.projectScope).toEqual({projectId: 'project-4', source: 'url'});
        expect(host.auth.user).toEqual({
            id: 'user-9',
            name: 'Review User',
            roles: ['REVIEWER'],
            permissions: ['PUSH_QUALITY_READ'],
        });
        expect(Object.keys(host.auth.user ?? {})).not.toContain('sessionToken');
    });
});
