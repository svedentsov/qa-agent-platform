// Agent Extended API
export {
  agentExtendedApi,
  executeCoverageAnalyzer,
  executeTestCaseGenerator,
  executeTestDesigner,
  executeDebtAnalyzer,
  executeRequirementTracer,
  executeQualityGate,
} from './agentExtendedApi';

export type {
  AgentResult,
  CoverageAnalyzerRequest,
  TestCaseGeneratorRequest,
  TestDesignerRequest,
  DebtAnalyzerRequest,
  RequirementTracerRequest,
  QualityGateRequest,
  GeneratedTestCase,
  CoverageAnalysis,
  DebtAnalysis,
  QualityGateResult as QualityGateResultType,
} from './agentExtendedApi';