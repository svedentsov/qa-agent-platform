// Agent Extended API
export {
  agentExtendedApi,
  executeCoverageAnalyzer,
  executeTestCaseGenerator,
  executeTestDesigner,
  executeDebtAnalyzer,
  executeClustering,
  executeQualityGate,
} from './agentExtendedApi';

export type {
  AgentResult,
  CoverageAnalyzerRequest,
  TestCaseGeneratorRequest,
  TestDesignerRequest,
  DebtAnalyzerRequest,
  ClusteringRequest,
  QualityGateRequest,
  GeneratedTestCase,
  CoverageAnalysis,
  ClusteringResult,
  DebtAnalysis,
  QualityGateResult,
  QualityGateResult as QualityGateResultType,
} from './agentExtendedApi';
