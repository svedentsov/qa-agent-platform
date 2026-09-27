import {useEffect, useState} from 'react';
import {type QueryClient, useQueryClient} from '@tanstack/react-query';
import {type NavigationBlocker, type NavigationPreparationRequest, useRouter,} from '../../../hooks/useRouter';
import {useTestCasesStore} from '../../tms/useTestCasesStore';
import {type AuthStatus, useAuthStore, type UserProfile} from '../../../state/useUserStore';

export type PushQualityRouter = {
    pathname: string;
    search: string;
    hash: string;
    navigate: (path: string | null) => void;
    replace: (path: string | null) => void;
    registerNavigationBlocker: (blocker: NavigationBlocker) => () => void;
};

export type PushQualityAuthUser = Pick<UserProfile, 'id' | 'name'> & {
    roles: readonly string[];
    permissions: readonly string[];
};

export type PushQualityAuth = {
    status: AuthStatus;
    isAuthenticated: boolean;
    user: PushQualityAuthUser | null;
};

export type PushQualityProjectScope = {
    projectId: string | null;
    source: 'url' | 'host-selection' | 'none';
};

export type PushQualityJsonResponse<T> = {
    data: T;
    status: number;
    headers: Headers;
};

/**
 * Transport boundary for JSON commands/queries and unmodified upload/download
 * bodies. HTTP client implementations are supplied by the API-client package.
 */
export type PushQualityTransport = {
    json<T>(path: string, init?: RequestInit): Promise<PushQualityJsonResponse<T>>;
    raw(path: string, init?: RequestInit): Promise<Response>;
};

export type PushQualityHost = {
    router: PushQualityRouter;
    queryClient: QueryClient;
    auth: PushQualityAuth;
    projectScope: PushQualityProjectScope;
    transport: PushQualityTransport;
};

export type PushQualityHostAdapterDependencies = {
    router: PushQualityRouter;
    queryClient: QueryClient;
    auth: PushQualityAuth;
    projectScope: PushQualityProjectScope;
    transport: PushQualityTransport;
};

/** Builds the feature-facing contract without adding providers or clients. */
export const createPushQualityHostAdapter = ({
                                                 router,
                                                 queryClient,
                                                 auth,
                                                 projectScope,
                                                 transport,
                                             }: PushQualityHostAdapterDependencies): PushQualityHost => ({
    router: {
        pathname: router.pathname,
        search: router.search,
        hash: router.hash,
        navigate: router.navigate,
        replace: router.replace,
        registerNavigationBlocker: router.registerNavigationBlocker,
    },
    queryClient,
    auth: {
        status: auth.status,
        isAuthenticated: auth.isAuthenticated,
        user: auth.user
            ? {
                id: auth.user.id,
                name: auth.user.name,
                roles: [...auth.user.roles],
                permissions: [...auth.user.permissions],
            }
            : null,
    },
    projectScope: {...projectScope},
    transport,
});

const useLocationHash = (): string => {
    const [hash, setHash] = useState(() => window.location.hash);

    useEffect(() => {
        const syncHash = () => setHash(window.location.hash);
        window.addEventListener('hashchange', syncHash);
        window.addEventListener('popstate', syncHash);
        return () => {
            window.removeEventListener('hashchange', syncHash);
            window.removeEventListener('popstate', syncHash);
        };
    }, []);

    return hash;
};

export const usePushQualityRouter = (): PushQualityRouter => {
    const platformRouter = useRouter();
    const hash = useLocationHash();
    return {
        pathname: platformRouter.pathname,
        search: platformRouter.search,
        hash,
        navigate: platformRouter.navigate,
        replace: platformRouter.replace,
        registerNavigationBlocker: platformRouter.registerNavigationBlocker,
    };
};

/** Adapts the current platform services; no feature-owned provider is created. */
export const usePushQualityHost = (transport: PushQualityTransport): PushQualityHost => {
    const router = usePushQualityRouter();
    const queryClient = useQueryClient();
    const status = useAuthStore((state) => state.status);
    const isAuthenticated = useAuthStore((state) => state.isAuthenticated);
    const platformUser = useAuthStore((state) => state.user);
    const selectedProjectId = useTestCasesStore((state) => state.selectedProjectId);
    const urlProjectId = new URLSearchParams(router.search).get('projectId');

    const user = platformUser
        ? {
            id: platformUser.id,
            name: platformUser.name,
            roles: platformUser.roles ?? [],
            permissions: platformUser.permissions ?? [],
        }
        : null;

    return createPushQualityHostAdapter({
        router,
        queryClient,
        auth: {status, isAuthenticated, user},
        projectScope: urlProjectId
            ? {projectId: urlProjectId, source: 'url'}
            : selectedProjectId
                ? {projectId: selectedProjectId, source: 'host-selection'}
                : {projectId: null, source: 'none'},
        transport,
    });
};

export type PushQualityNavigationRequest = NavigationPreparationRequest;
