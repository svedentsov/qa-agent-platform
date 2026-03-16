export { CoverageAnalysisResult } from './CoverageAnalysisResult';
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