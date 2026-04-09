import { useMemo } from 'react';
import { useRouter } from '../../../hooks/useRouter';

export const useIssueParams = () => {
    const { pathname, search } = useRouter();

    return useMemo(() => {
        const searchParams = new URLSearchParams(search);
        const issueIdMatch = pathname.match(/\/issues\/([a-f0-9-]+)/i);
        const issueId = issueIdMatch ? issueIdMatch[1] : null;
        const projectId = searchParams.get('projectId');
        const tab = searchParams.get('tab') || 'details';

        return {
            issueId,
            projectId,
            tab
        };
    }, [pathname, search]);
};

export const useIssueProjectParams = () => {
    const { pathname, search } = useRouter();

    return useMemo(() => {
        const searchParams = new URLSearchParams(search);
        const projectIdMatch = pathname.match(/\/issues\/projects\/([a-f0-9-]+)/i);
        const projectId = projectIdMatch ? projectIdMatch[1] : null;
        const tab = searchParams.get('tab') || 'list';
        const view = searchParams.get('view') || 'table';

        return {
            projectId,
            tab,
            view
        };
    }, [pathname, search]);
};
