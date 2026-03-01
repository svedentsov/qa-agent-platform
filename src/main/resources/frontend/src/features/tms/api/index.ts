// Agent Extended API
export {
  agentExtendedApi,
  executeAdversarialTester,
  executeCoverageAnalyzer,
  executeTestCaseGenerator,
  executeTestDesigner,
  executeClustering,
  executeDebtAnalyzer,
  executeRequirementTracer,
  executeQualityGate,
} from './agentExtendedApi';

export type {
  AgentResult,
  AdversarialTesterRequest,
  CoverageAnalyzerRequest,
  TestCaseGeneratorRequest,
  TestDesignerRequest,
  ClusteringRequest,
  DebtAnalyzerRequest,
  RequirementTracerRequest,
  QualityGateRequest,
  GeneratedTestCase,
  CoverageAnalysis,
  ClusteringResult,
  DebtAnalysis,
  QualityGateResult as QualityGateResultType,
} from './agentExtendedApi';