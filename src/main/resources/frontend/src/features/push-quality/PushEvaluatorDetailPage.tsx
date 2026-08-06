import React from 'react';
import { PushEvaluatorDetailWorkspace } from './PushEvaluatorDetailWorkspace';

export interface PushEvaluatorDetailPageProps {
  evaluatorCode: string;
}

export const PushEvaluatorDetailPage: React.FC<PushEvaluatorDetailPageProps> = ({
  evaluatorCode,
}) => <PushEvaluatorDetailWorkspace evaluatorCode={evaluatorCode} />;

export default PushEvaluatorDetailPage;
