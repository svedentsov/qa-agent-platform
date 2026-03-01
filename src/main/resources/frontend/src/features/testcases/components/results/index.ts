export { CoverageAnalysisResult } from './CoverageAnalysisResult';
export { ClusteringResultView } from './ClusteringResultView';
export { DebtAnalysisResult } from './DebtAnalysisResult';
export { QualityGateResult } from './QualityGateResult';
export { GeneratedTestCasesResult } from './GeneratedTestCasesResult';

// Re-export types
export type { 
  CoverageGap, 
  RiskArea, 
  PriorityAction, 
  CoverageAnalysisData 
} from './CoverageAnalysisResult';

export type { 
  Cluster, 
  PotentialDuplicate, 
  ClusteringData 
} from './ClusteringResultView';

export type { 
  DebtItem, 
  DebtCategory, 
  CriticalItem, 
  PriorityAction as DebtPriorityAction,
  DebtAnalysisData 
} from './DebtAnalysisResult';

export type { 
  CriterionResult, 
  Risk, 
  RiskAssessment, 
  Recommendation, 
  SignOff, 
  QualityGateData 
} from './QualityGateResult';

export type { 
  GeneratedTestCaseStep, 
  GeneratedTestCase 
} from './GeneratedTestCasesResult';
