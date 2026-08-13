import { describe, expect, it } from 'vitest';
import {
  parseV2EvaluatorResultsWithDiagnostics,
  sortV2EvaluatorResults,
  v2EvaluatorCategory,
  v2EvaluatorOutcomeLabel,
  v2EvaluatorScore,
  v2EvaluatorSummary,
} from './pushQualityRowV2Presentation';

const identity = {
  evaluatorVersionId: '40000000-0000-4000-8000-000000000001',
  evaluatorVersion: 2,
  definitionDigest: 'a'.repeat(64),
  familyCode: 'CONTENT_QUALITY',
  taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
  applicable: true,
  decisionAuthority: 'ADVISORY_ONLY',
};

describe('pushQualityRowV2Presentation evaluator results', () => {
  it('keeps categorical v1 readable and presents numeric v2 as a score', () => {
    const parsed = parseV2EvaluatorResultsWithDiagnostics({
      evaluatorResults: [
        {
          ...identity,
          evaluatorCode: 'LEGACY_CATEGORY',
          status: 'COMPLETED',
          resultSchemaVersion: 'push-evaluator-result-envelope-v1',
          outcomeCode: 'COMPLIANT',
          safeSummaryCode: 'RULE_COMPLIANT',
          score: 100,
          scoreContribution: 100,
          penaltyContribution: 0,
        },
        {
          ...identity,
          evaluatorCode: 'NUMERIC_RELEVANCE',
          status: 'COMPLETED',
          resultSchemaVersion: 'push-evaluator-result-envelope-v2',
          outcomeCode: null,
          safeSummaryCode: 'NUMERIC_SCORE_AVAILABLE',
          score: 75,
          scoreContribution: 30,
          penaltyContribution: null,
          rawScore: 0.75,
          reason: 'Сообщение в основном соответствует критерию.',
          evidence: [{
            field: 'DESCRIPTION',
            quote: 'Ваш заказ готов',
            occurrence: 1,
          }],
          scoreScaleVersion: 'push-evaluator-score-scale-v1',
          applicability: 'APPLICABLE',
          executionStatus: 'COMPLETED',
          scoreGroupId: 'QUALITY',
          configuredFormulaWeight: 0.4,
          effectiveFormulaWeight: 0.4,
          weightedFormulaContribution: 0.3,
        },
      ],
    });

    expect(parsed.rejectedCount).toBe(0);
    expect(parsed.results).toHaveLength(2);
    const numeric = parsed.results.find(result => result.evaluatorCode === 'NUMERIC_RELEVANCE')!;
    const legacy = parsed.results.find(result => result.evaluatorCode === 'LEGACY_CATEGORY')!;

    expect(v2EvaluatorCategory(numeric)).toBe('scored');
    expect(v2EvaluatorOutcomeLabel(numeric)).toBe('Оценка 75 из 100');
    expect(v2EvaluatorSummary(numeric)).toBe('Сообщение в основном соответствует критерию.');
    expect(v2EvaluatorScore(numeric)).toBe('75 / 100');
    expect(numeric.evidence).toEqual([{
      field: 'DESCRIPTION', quote: 'Ваш заказ готов', occurrence: 1,
    }]);

    expect(v2EvaluatorCategory(legacy)).toBe('compliant');
    expect(v2EvaluatorOutcomeLabel(legacy)).toBe('Соответствует правилу');
    expect(sortV2EvaluatorResults(parsed.results).map(result => result.evaluatorCode))
      .toEqual(['NUMERIC_RELEVANCE', 'LEGACY_CATEGORY']);
  });

  it('rejects a technical failure that attempts to masquerade as score zero', () => {
    const parsed = parseV2EvaluatorResultsWithDiagnostics({
      evaluatorResults: [{
        ...identity,
        evaluatorCode: 'NUMERIC_FAILED',
        status: 'FAILED',
        resultSchemaVersion: 'push-evaluator-result-envelope-v2',
        outcomeCode: null,
        safeSummaryCode: 'MODEL_ERROR',
        score: null,
        scoreContribution: null,
        penaltyContribution: null,
        rawScore: 0,
        reason: 'Подставленный результат',
        evidence: [],
        scoreScaleVersion: 'push-evaluator-score-scale-v1',
        applicability: 'APPLICABLE',
        executionStatus: 'MODEL_ERROR',
        scoreGroupId: 'QUALITY',
        configuredFormulaWeight: 1,
        effectiveFormulaWeight: null,
        weightedFormulaContribution: null,
      }],
    });

    expect(parsed.results).toEqual([]);
    expect(parsed.rejectedCount).toBe(1);
  });
});
