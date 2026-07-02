/**
 * API для поиска похожих тест-кейсов.
 */
import { api } from '../../../api';
import {
  SimilarityCategoryType,
  DuplicatePair,
  DuplicateScanResult
} from '../types';

export interface SimilarTestCase {
    id: string;
    title: string;
    similarityScore: number;
    category: SimilarityCategoryType;
    matchReasons: string[];
    differences: string[];
}

export interface SimilarityAnalysisResponse {
    sourceTestCaseId: string;
    similarCases: SimilarTestCase[];
    totalFound: number;
    analysisTimeMs: number;
}

export interface SimilarityRequest {
    projectId: string;
    threshold?: number;
    limit?: number;
}

const BASE_URL = '/tms/test-cases';

/**
 * Поиск похожих тест-кейсов для одного тест-кейса.
 * Использует duplicate scan API.
 */
export async function findSimilarTestCases(
    testCaseId: string,
    options: SimilarityRequest
): Promise<SimilarityAnalysisResponse> {
    // Используем duplicate scan для одного тест-кейса
    const response = await api.post<DuplicateScanResult>(`${BASE_URL}/duplicates/scan`, {
        testCaseIds: [testCaseId],
        projectId: options.projectId,
        similarityThreshold: options.threshold ?? 0.7,
        includeActions: false,
        autoApply: false
    });

    const result: DuplicateScanResult = response.data;

    // Конвертируем DuplicatePair в SimilarTestCase
    const similarCases: SimilarTestCase[] = result.pairs
        .filter((pair: DuplicatePair) => pair.testCaseAId === testCaseId || pair.testCaseBId === testCaseId)
        .map((pair: DuplicatePair) => {
            const isSourceA = pair.testCaseAId === testCaseId;
            return {
                id: isSourceA ? pair.testCaseBId : pair.testCaseAId,
                title: isSourceA ? pair.testCaseBTitle : pair.testCaseATitle,
                similarityScore: pair.similarityScore,
                category: pair.category,
                matchReasons: pair.matchReasons,
                differences: pair.differences
            };
        });

    return {
        sourceTestCaseId: testCaseId,
        similarCases,
        totalFound: similarCases.length,
        analysisTimeMs: result.durationMs
    };
}

/**
 * Пакетный поиск похожих тест-кейсов для нескольких тест-кейсов.
 * Использует duplicate scan API.
 */
export async function findSimilarTestCasesBatch(
    testCaseIds: string[],
    options: SimilarityRequest
): Promise<SimilarityAnalysisResponse> {
    const response = await api.post<DuplicateScanResult>(`${BASE_URL}/duplicates/scan`, {
        testCaseIds,
        projectId: options.projectId,
        similarityThreshold: options.threshold ?? 0.7,
        includeActions: true,
        autoApply: false
    });

    const result: DuplicateScanResult = response.data;

    // Конвертируем все пары в SimilarTestCase
    const similarCases: SimilarTestCase[] = result.pairs.map((pair: DuplicatePair) => ({
        id: pair.testCaseBId,
        title: pair.testCaseBTitle,
        similarityScore: pair.similarityScore,
        category: pair.category,
        matchReasons: pair.matchReasons,
        differences: pair.differences
    }));

    return {
        sourceTestCaseId: testCaseIds[0] || '',
        similarCases,
        totalFound: result.duplicateCount,
        analysisTimeMs: result.durationMs
    };
}
