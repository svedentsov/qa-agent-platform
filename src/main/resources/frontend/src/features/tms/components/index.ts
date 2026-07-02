// Result Components
export {
  CoverageAnalysisResult,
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
// Компоненты таблицы ИИ-агентов
export { AIAgentsTable, AIAgentHistoryTable } from './AIAgentsTable';
export type { AgentConfig, ExecutionRecord } from './AIAgentsTable';
