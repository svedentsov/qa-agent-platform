/**
 * API для генерации тестовых данных RAG-систем
 */

export interface ExpectedBehavior {
  shouldAskClarification: boolean;
  expectedClarificationQuestions: string[];
  shouldAcknowledgeUncertainty: boolean;
  shouldProvidePartialAnswer: boolean;
  expectedResponseType: string;
  expectedKeywords: string[];
  minRelevanceScore: number;
}

export interface DialogTurn {
  turnNumber: number;
  userMessage: string;
  expectedAgentResponse: string;
  contextUpdate: string;
  possibleClarifications: string[];
}

export interface RagTestScenario {
  id: string;
  type: string;
  domain?: string;
  language?: string;
  query: string;
  dialogTurns?: DialogTurn[];
  expectedBehavior: ExpectedBehavior;
  metadata?: Record<string, unknown>;
  tags: string[];
  difficultyLevel?: number;
  difficulty: number;
  rationale?: string;
}

export interface RagTestDataRequest {
  generationType: 'ambiguous_intent' | 'multi_turn' | 'noisy' | 'out_of_domain' | 'contradictory';
  domain: string;
  count: number;
  language?: string;
  knowledgeBaseTopics?: string[];
  conversationContext?: Record<string, unknown>;
  noiseLevel?: 'LOW' | 'MEDIUM' | 'HIGH';
  turnsCount?: number;
  minDifficulty?: number;
  maxDifficulty?: number;
  tags?: string[];
  seed?: number;
}

export interface RagTestDataResponse {
  success: boolean;
  scenarios: RagTestScenario[];
  generationType: string;
  domain: string;
  totalCount: number;
  message: string;
  error?: string;
  generationTimeMs?: number;
  requestId?: string;
}

export interface GenerationType {
  id: string;
  name: string;
  description: string;
  icon: string;
}

const API_BASE = '/api/rag-test-data';

/**
 * Получить доступные типы генерации
 */
export async function getGenerationTypes(): Promise<GenerationType[]> {
  const response = await fetch(`${API_BASE}/types`);
  if (!response.ok) {
    throw new Error(`Не удалось загрузить типы генерации: ${response.statusText}`);
  }
  return response.json();
}

/**
 * Сгенерировать тестовые данные
 */
export async function generateRagTestData(request: RagTestDataRequest): Promise<RagTestDataResponse> {
  const response = await fetch(`${API_BASE}/generate`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(request),
  });
  
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText }));
    throw new Error(error.message || `Не удалось сгенерировать данные: ${response.statusText}`);
  }
  
  return response.json();
}

/**
 * Сгенерировать тестовые данные определённого типа
 */
export async function generateByType(
  type: RagTestDataRequest['generationType'],
  request: Partial<RagTestDataRequest>
): Promise<RagTestDataResponse> {
  const response = await fetch(`${API_BASE}/generate/${type}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(request),
  });
  
  if (!response.ok) {
    const error = await response.json().catch(() => ({ message: response.statusText }));
    throw new Error(error.message || `Не удалось сгенерировать данные: ${response.statusText}`);
  }
  
  return response.json();
}

/**
 * Экспорт сценариев в JSON
 */
export function exportScenariosAsJson(scenarios: RagTestScenario[]): string {
  return JSON.stringify(scenarios, null, 2);
}

/**
 * Экспорт сценариев в CSV
 */
export function exportScenariosAsCsv(scenarios: RagTestScenario[]): string {
  if (scenarios.length === 0) return '';
  
  const headers = ['id', 'type', 'query', 'expectedResponseType', 'shouldAskClarification', 'difficulty', 'tags'];
  const rows = scenarios.map(s => [
    s.id,
    s.type,
    `"${s.query.replace(/"/g, '""')}"`,
    s.expectedBehavior?.expectedResponseType || '',
    s.expectedBehavior?.shouldAskClarification || false,
    s.difficulty,
    s.tags.join(';')
  ]);
  
  return [headers.join(','), ...rows.map(r => r.join(','))].join('\n');
}
