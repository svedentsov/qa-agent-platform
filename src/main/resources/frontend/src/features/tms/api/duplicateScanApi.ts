import { api } from '../../../api';
import {
  DuplicateScanRequest,
  DuplicateScanResult,
  ApplyActionRequest,
  ActionResult,
  ScanSession,
  SessionStatistics,
  ScanProgressEvent
} from '../types';

const BASE_URL = '/tms/test-cases/duplicates';

/**
 * Запустить сканирование на дубликаты
 */
export const scanForDuplicates = async (request: DuplicateScanRequest): Promise<DuplicateScanResult> => {
  const response = await api.post<DuplicateScanResult>(`${BASE_URL}/scan`, {
    testCaseIds: request.testCaseIds,
    projectId: request.projectId,
    similarityThreshold: request.similarityThreshold ?? 0.7,
    includeActions: request.includeActions ?? true,
    autoApply: request.autoApply ?? false
  });
  return response.data;
};

/**
 * Создать EventSource для потокового сканирования
 */
export const createScanStream = (request: DuplicateScanRequest): EventSource => {
  const params = new URLSearchParams();
  request.testCaseIds.forEach(id => params.append('testCaseIds', id));
  if (request.projectId) params.append('projectId', request.projectId);
  params.append('similarityThreshold', String(request.similarityThreshold ?? 0.7));
  params.append('includeActions', String(request.includeActions ?? true));
  params.append('autoApply', String(request.autoApply ?? false));

  // Note: EventSource doesn't support POST, so we use the regular scan endpoint
  // and poll for progress. For real SSE, backend would need GET endpoint.
  const eventSource = new EventSource(`/api/v1${BASE_URL}/scan/stream?${params}`);
  return eventSource;
};

/**
 * Применить действие к паре дубликатов
 */
export const applyDuplicateAction = async (request: ApplyActionRequest): Promise<ActionResult> => {
  const response = await api.post<ActionResult>(`${BASE_URL}/apply-action`, {
    sessionId: request.sessionId,
    primaryTestCaseId: request.primaryTestCaseId,
    duplicateTestCaseId: request.duplicateTestCaseId,
    action: request.action,
    reason: request.reason
  });
  return response.data;
};

/**
 * Получить историю сканирований проекта
 */
export const getScanHistory = async (projectId: string): Promise<ScanSession[]> => {
  const response = await api.get<ScanSession[]>(`${BASE_URL}/history/${projectId}`);
  return response.data;
};

/**
 * Получить результаты сессии сканирования
 */
export const getScanSession = async (sessionId: string): Promise<ScanSession> => {
  const response = await api.get<ScanSession>(`${BASE_URL}/session/${sessionId}`);
  return response.data;
};

/**
 * Получить статистику по проекту
 */
export const getProjectStatistics = async (projectId: string): Promise<SessionStatistics> => {
  const response = await api.get<SessionStatistics>(`${BASE_URL}/statistics/${projectId}`);
  return response.data;
};

/**
 * Хук для сканирования с SSE прогрессом
 */
export class DuplicateScanStream {
  private eventSource: EventSource | null = null;
  private onProgress: ((event: ScanProgressEvent) => void) | null = null;
  private onError: ((error: Error) => void) | null = null;
  private onComplete: ((result: DuplicateScanResult) => void) | null = null;

  constructor(
    private request: DuplicateScanRequest
  ) {}

  setOnProgress(callback: (event: ScanProgressEvent) => void): this {
    this.onProgress = callback;
    return this;
  }

  setOnError(callback: (error: Error) => void): this {
    this.onError = callback;
    return this;
  }

  setOnComplete(callback: (result: DuplicateScanResult) => void): this {
    this.onComplete = callback;
    return this;
  }

  start(): void {
    // Для SSE используем POST запрос через fetch, так как EventSource поддерживает только GET
    const url = `/api/v1${BASE_URL}/scan/stream`;
    
    fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        testCaseIds: this.request.testCaseIds,
        projectId: this.request.projectId,
        similarityThreshold: this.request.similarityThreshold ?? 0.7,
        includeActions: this.request.includeActions ?? true,
        autoApply: this.request.autoApply ?? false
      })
    })
    .then(response => {
      if (!response.ok) {
        throw new Error(`Ошибка HTTP: статус ${response.status}`);
      }
      
      const reader = response.body?.getReader();
      if (!reader) {
        throw new Error('Тело ответа отсутствует');
      }

      const decoder = new TextDecoder();
      let buffer = '';

      const processLine = (line: string) => {
        if (line.startsWith('data:')) {
          const data = line.slice(5).trim();
          if (data) {
            try {
              const event = JSON.parse(data) as ScanProgressEvent;
              if (event.stage === 'COMPLETED' && this.onComplete) {
                // Финальное событие содержит результат
                this.onComplete({
                  scanId: event.sessionId,
                  totalScanned: 0,
                  duplicateCount: event.foundDuplicates.length,
                  pairs: event.foundDuplicates,
                  byCategory: {},
                  summary: event.message,
                  durationMs: 0
                });
              } else if (this.onProgress) {
                this.onProgress(event);
              }
            } catch (e) {
              console.warn('Не удалось разобрать событие потока:', data, e);
            }
          }
        }
      };

      const readChunk = (): Promise<void> => {
        return reader.read().then(({ done, value }) => {
          if (done) {
            return;
          }

          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split('\n');
          buffer = lines.pop() || '';

          lines.forEach(processLine);

          return readChunk();
        });
      };

      return readChunk();
    })
    .catch(error => {
      if (this.onError) {
        this.onError(error);
      }
    });
  }

  stop(): void {
    if (this.eventSource) {
      this.eventSource.close();
      this.eventSource = null;
    }
  }
}

/**
 * Запустить сканирование с прогрессом
 */
export const scanWithProgress = (
  request: DuplicateScanRequest,
  onProgress: (event: ScanProgressEvent) => void
): Promise<DuplicateScanResult> => {
  return new Promise((resolve, reject) => {
    const stream = new DuplicateScanStream(request);
    
    stream
      .setOnProgress(onProgress)
      .setOnComplete(resolve)
      .setOnError(reject)
      .start();
  });
};
