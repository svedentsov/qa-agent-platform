// Agent Extended API
export {
  agentExtendedApi,
  executeCoverageAnalyzer,
  executeTestCaseGenerator,
  executeTestDesigner,
  executeDebtAnalyzer,
  executeQualityGate,
} from './agentExtendedApi';

export type {
  AgentResult,
  CoverageAnalyzerRequest,
  TestCaseGeneratorRequest,
  TestDesignerRequest,
  DebtAnalyzerRequest,
  QualityGateRequest,
  GeneratedTestCase,
  CoverageAnalysis,
  DebtAnalysis,
  QualityGateResult as QualityGateResultType,
} from './agentExtendedApi';
