// Agent Extended API
export {
  agentExtendedApi,
  executeAdversarialTester,
  executeCoverageAnalyzer,
  executeTestCaseGenerator,
  executeTestDesigner,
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
  DebtAnalyzerRequest,
  RequirementTracerRequest,
  QualityGateRequest,
  GeneratedTestCase,
  CoverageAnalysis,
  DebtAnalysis,
  QualityGateResult as QualityGateResultType,
} from './agentExtendedApi';