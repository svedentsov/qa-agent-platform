import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { PushEvaluatorLibraryPage } from './PushEvaluatorLibraryPage';

export interface PushEvaluatorDetailPageProps {
  evaluatorCode: string;
}

export const PushEvaluatorDetailPage: React.FC<PushEvaluatorDetailPageProps> = ({
  evaluatorCode,
}) => {
  const { replace, search } = useRouter();
  const target = useMemo(() => {
    const parameters = new URLSearchParams(search);
    parameters.set('peek', evaluatorCode);
    return `/ai-agent-testing/push-quality/evaluators?${parameters}`;
  }, [evaluatorCode, search]);

  useEffect(() => {
    replace(target);
  }, [replace, target]);

  return <PushEvaluatorLibraryPage />;
};

export default PushEvaluatorDetailPage;
