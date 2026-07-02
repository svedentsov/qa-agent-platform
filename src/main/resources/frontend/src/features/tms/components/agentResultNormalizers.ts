import {
  CoverageAnalysisData,
  DebtAnalysisData,
  GeneratedTestCase,
  QualityGateData
} from './results';

type CoverageSeverity = CoverageAnalysisData['coverageGaps'][number]['severity'];
type CoveragePriority = CoverageAnalysisData['priorityActions'][number]['priority'];
type CoverageEffort = CoverageAnalysisData['priorityActions'][number]['effort'];
type DebtEffort = DebtAnalysisData['debtCategories'][number]['items'][number]['effort'];
type DebtImpact = DebtAnalysisData['criticalItems'][number]['impact'];
type DebtTrend = DebtAnalysisData['debtTrend'];
type QualityDecision = QualityGateData['decision'];
type QualitySeverity = QualityGateData['riskAssessment']['risks'][number]['severity'];
type QualityPriority = QualityGateData['recommendations'][number]['priority'];
type TestCaseType = GeneratedTestCase['type'];
type AutomationPotential = NonNullable<GeneratedTestCase['automationPotential']>;

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const readRecord = (value: unknown): Record<string, unknown> => isRecord(value) ? value : {};

const readString = (value: unknown, fallback = ''): string => {
  if (typeof value === 'string') {
    return value;
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  return fallback;
};

const readOptionalString = (value: unknown): string | undefined => {
  const text = readString(value).trim();
  return text || undefined;
};

const readNumber = (value: unknown, fallback = 0): number => {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === 'string' && value.trim()) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }
  return fallback;
};

const readBoolean = (value: unknown, fallback = false): boolean => {
  if (typeof value === 'boolean') {
    return value;
  }
  return fallback;
};

const readStringArray = (value: unknown): string[] =>
  Array.isArray(value) ? value.map((item) => readString(item)).filter(Boolean) : [];

const readRecordArray = <T,>(value: unknown, mapper: (record: Record<string, unknown>) => T): T[] =>
  Array.isArray(value) ? value.filter(isRecord).map(mapper) : [];

const readCoverageSeverity = (value: unknown): CoverageSeverity =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readCoveragePriority = (value: unknown): CoveragePriority =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readCoverageEffort = (value: unknown): CoverageEffort =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readDebtEffort = (value: unknown): DebtEffort =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readDebtImpact = (value: unknown): DebtImpact =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readDebtTrend = (value: unknown): DebtTrend =>
  value === 'INCREASING' || value === 'STABLE' || value === 'DECREASING' ? value : 'STABLE';

const readQualityDecision = (value: unknown): QualityDecision =>
  value === 'GO' || value === 'NO_GO' || value === 'CONDITIONAL_GO' ? value : 'NO_GO';

const readQualitySeverity = (value: unknown): QualitySeverity =>
  value === 'CRITICAL' || value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readQualityPriority = (value: unknown): QualityPriority =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' ? value : 'LOW';

const readTestCaseType = (value: unknown): TestCaseType =>
  value === 'POSITIVE' || value === 'NEGATIVE' || value === 'EDGE_CASE' ? value : 'POSITIVE';

const readAutomationPotential = (value: unknown): AutomationPotential =>
  value === 'HIGH' || value === 'MEDIUM' || value === 'LOW' || value === 'NONE' ? value : 'NONE';

export const normalizeCoverageAnalysisData = (value: unknown): CoverageAnalysisData => {
  const output = readRecord(value);
  const coverageByType = readRecord(output.coverageByType);

  return {
    coveragePercentage: readNumber(output.coveragePercentage),
    coverageByType: {
      positive: readNumber(coverageByType.positive),
      negative: readNumber(coverageByType.negative),
      edgeCase: readNumber(coverageByType.edgeCase)
    },
    coverageGaps: readRecordArray(output.coverageGaps, (gap) => ({
      area: readString(gap.area, 'Не указано'),
      description: readString(gap.description),
      severity: readCoverageSeverity(gap.severity),
      suggestedTests: readStringArray(gap.suggestedTests)
    })),
    riskAreas: readRecordArray(output.riskAreas, (risk) => ({
      area: readString(risk.area, 'Не указано'),
      riskLevel: readCoverageSeverity(risk.riskLevel),
      reason: readString(risk.reason),
      mitigation: readString(risk.mitigation)
    })),
    recommendations: readStringArray(output.recommendations),
    priorityActions: readRecordArray(output.priorityActions, (action) => ({
      action: readString(action.action),
      priority: readCoveragePriority(action.priority),
      effort: readCoverageEffort(action.effort)
    }))
  };
};

export const normalizeDebtAnalysisData = (value: unknown): DebtAnalysisData => {
  const output = readRecord(value);

  return {
    totalDebtScore: readNumber(output.totalDebtScore),
    debtCategories: readRecordArray(output.debtCategories, (category) => ({
      category: readString(category.category, 'Без категории'),
      score: readNumber(category.score),
      description: readString(category.description),
      items: readRecordArray(category.items, (item) => ({
        testCaseId: readString(item.testCaseId),
        issue: readString(item.issue),
        recommendation: readString(item.recommendation),
        effort: readDebtEffort(item.effort)
      }))
    })),
    criticalItems: readRecordArray(output.criticalItems, (item) => ({
      testCaseId: readString(item.testCaseId),
      title: readString(item.title, 'Без названия'),
      issue: readString(item.issue),
      impact: readDebtImpact(item.impact),
      recommendation: readString(item.recommendation)
    })),
    criticalItemsCount: readNumber(output.criticalItemsCount),
    estimatedEffortHours: readNumber(output.estimatedEffortHours),
    priorityActions: readRecordArray(output.priorityActions, (action) => ({
      action: readString(action.action),
      priority: readNumber(action.priority),
      effort: readDebtEffort(action.effort),
      impact: readDebtImpact(action.impact)
    })),
    recommendations: readStringArray(output.recommendations),
    debtTrend: readDebtTrend(output.debtTrend)
  };
};

export const normalizeQualityGateData = (value: unknown): QualityGateData => {
  const output = readRecord(value);
  const riskAssessment = readRecord(output.riskAssessment);
  const signOff = readRecord(output.signOff);

  return {
    passed: readBoolean(output.passed),
    overallScore: readNumber(output.overallScore),
    decision: readQualityDecision(output.decision),
    criteriaResults: readRecordArray(output.criteriaResults, (criterion) => ({
      criterion: readString(criterion.criterion, 'Без критерия'),
      target: readNumber(criterion.target),
      actual: readNumber(criterion.actual),
      passed: readBoolean(criterion.passed),
      weight: readNumber(criterion.weight),
      notes: readString(criterion.notes)
    })),
    riskAssessment: {
      overallRisk: readQualitySeverity(riskAssessment.overallRisk),
      risks: readRecordArray(riskAssessment.risks, (risk) => ({
        area: readString(risk.area, 'Не указано'),
        severity: readQualitySeverity(risk.severity),
        description: readString(risk.description),
        mitigation: readString(risk.mitigation)
      }))
    },
    recommendations: readRecordArray(output.recommendations, (recommendation) => ({
      priority: readQualityPriority(recommendation.priority),
      recommendation: readString(recommendation.recommendation),
      impact: readString(recommendation.impact)
    })),
    blockers: readStringArray(output.blockers),
    criticalIssuesCount: readNumber(output.criticalIssuesCount),
    conditionsForGo: readStringArray(output.conditionsForGo),
    signOff: {
      ready: readBoolean(signOff.ready),
      confidence: readNumber(signOff.confidence),
      nextSteps: readStringArray(signOff.nextSteps)
    }
  };
};

const normalizeGeneratedTestCase = (testCase: Record<string, unknown>): GeneratedTestCase => ({
  title: readString(testCase.title, 'Без названия'),
  description: readOptionalString(testCase.description),
  type: readTestCaseType(testCase.type),
  priority: readCoveragePriority(testCase.priority),
  preconditions: readOptionalString(testCase.preconditions),
  steps: readRecordArray(testCase.steps, (step) => ({
    action: readString(step.action),
    testData: readOptionalString(step.testData),
    expectedResult: readOptionalString(step.expectedResult)
  })),
  expectedResult: readString(testCase.expectedResult),
  tags: readStringArray(testCase.tags),
  estimatedDuration: readNumber(testCase.estimatedDuration),
  automationPotential: readAutomationPotential(testCase.automationPotential),
  relatedRequirements: readStringArray(testCase.relatedRequirements),
  projectId: readOptionalString(testCase.projectId),
  sourceId: readOptionalString(testCase.sourceId),
  generatedBy: readString(testCase.generatedBy, 'ИИ-агент'),
  generatedAt: readString(testCase.generatedAt),
  status: readString(testCase.status, 'DRAFT')
});

export const normalizeGeneratedTestCases = (value: unknown): GeneratedTestCase[] => {
  if (Array.isArray(value)) {
    return readRecordArray(value, normalizeGeneratedTestCase);
  }

  const output = readRecord(value);
  const candidates = output.testCases ?? output.generatedTestCases;
  return readRecordArray(candidates, normalizeGeneratedTestCase);
};
