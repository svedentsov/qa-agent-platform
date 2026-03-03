// Result Components
export {
  CoverageAnalysisResult,
  ClusteringResultView,
  DebtAnalysisResult,
  QualityGateResult,
  GeneratedTestCasesResult
} from './results';

// Result Types
export type {
  CoverageGap,
  RiskArea,
  PriorityAction,
  CoverageAnalysisData,
  Cluster,
  PotentialDuplicate,
  ClusteringData,
  DebtItem,
  DebtCategory,
  CriticalItem,
  DebtAnalysisData,
  CriterionResult,
  Risk,
  RiskAssessment,
  Recommendation,
  SignOff,
  QualityGateData,
  GeneratedTestCaseStep,
  GeneratedTestCase
} from './results';

// Main Components
export { TestCaseGeneratorModal } from './TestCaseGeneratorModal';
export { AgentExecutionProgress } from './AgentExecutionProgress';
export { AgentResultViewer } from './AgentResultViewer';

// Component Types
export type {
  ExecutionStatus,
  ProgressStep,
  AgentExecutionProgressProps
} from './AgentExecutionProgress';

export type {
  AgentResultType,
  AgentResult
} from './AgentResultViewer';
// AI Agents Table Components
export { AIAgentsTable, AIAgentHistoryTable } from './AIAgentsTable';
export type { AgentConfig, ExecutionRecord } from './AIAgentsTable';
