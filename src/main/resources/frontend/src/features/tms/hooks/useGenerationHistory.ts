import { useCallback, useEffect, useState } from 'react';

/**
 * Запись истории генерации для одного тест-кейса
 */
export interface GenerationRecord {
  testCaseId: string;
  projectId: string;
  duration: number; // в миллисекундах
  timestamp: number;
  tokensUsed?: number;
  success: boolean;
}

/**
 * Статистика генерации для проекта
 */
export interface GenerationStats {
  avgDuration: number; // средняя длительность в мс
  minDuration: number;
  maxDuration: number;
  totalGenerations: number;
  successRate: number; // 0-1
}

/**
 * Прогноз времени генерации
 */
export interface GenerationEstimate {
  estimatedDuration: number; // прогнозируемая длительность в мс
  confidence: 'low' | 'medium' | 'high'; // уверенность в прогнозе
  basedOnCount: number; // на скольких записях основан прогноз
}

const STORAGE_KEY = 'tms_generation_history';
const MAX_RECORDS_PER_PROJECT = 100;
const MAX_AGE_DAYS = 30;

/**
 * Хук для управления историей генераций тест-кейсов.
 * Хранит данные в localStorage и предоставляет статистику для прогнозирования.
 */
export function useGenerationHistory(projectId?: string) {
  const [records, setRecords] = useState<GenerationRecord[]>([]);

  // Загрузка истории из localStorage
  useEffect(() => {
    try {
      const stored = localStorage.getItem(STORAGE_KEY);
      if (stored) {
        const allRecords: GenerationRecord[] = JSON.parse(stored);
        // Фильтруем по проекту и возрасту
        const cutoffTime = Date.now() - MAX_AGE_DAYS * 24 * 60 * 60 * 1000;
        const filtered = allRecords.filter(r => 
          r.timestamp > cutoffTime &&
          (!projectId || r.projectId === projectId)
        );
        setRecords(filtered);
      }
    } catch (e) {
      console.error('Не удалось загрузить историю генерации:', e);
      setRecords([]);
    }
  }, [projectId]);

  /**
   * Сохраняет запись о генерации
   */
  const saveRecord = useCallback((record: GenerationRecord) => {
    setRecords(prev => {
      const newRecords = [...prev, record];
      
      // Ограничиваем количество записей
      const projectRecords = newRecords.filter(r => r.projectId === record.projectId);
      const otherRecords = newRecords.filter(r => r.projectId !== record.projectId);
      
      // Сортируем по времени и оставляем последние N записей для проекта
      projectRecords.sort((a, b) => b.timestamp - a.timestamp);
      const trimmedProjectRecords = projectRecords.slice(0, MAX_RECORDS_PER_PROJECT);
      
      const allRecords = [...trimmedProjectRecords, ...otherRecords];
      
      // Сохраняем в localStorage
      try {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(allRecords));
      } catch (e) {
        console.error('Не удалось сохранить историю генерации:', e);
      }
      
      return allRecords.filter(r => 
        (!projectId || r.projectId === projectId)
      );
    });
  }, [projectId]);

  /**
   * Вычисляет статистику по проекту
   */
  const getStats = useCallback((projectFilter?: string): GenerationStats | null => {
    const filterId = projectFilter || projectId;
    const filtered = filterId 
      ? records.filter(r => r.projectId === filterId)
      : records;
    
    const successRecords = filtered.filter(r => r.success);
    
    if (successRecords.length === 0) {
      return null;
    }
    
    const durations = successRecords.map(r => r.duration);
    const avgDuration = durations.reduce((a, b) => a + b, 0) / durations.length;
    const minDuration = Math.min(...durations);
    const maxDuration = Math.max(...durations);
    
    return {
      avgDuration,
      minDuration,
      maxDuration,
      totalGenerations: filtered.length,
      successRate: successRecords.length / filtered.length,
    };
  }, [records, projectId]);

  /**
   * Прогнозирует время генерации
   */
  const estimateDuration = useCallback((projectFilter?: string): GenerationEstimate => {
    const stats = getStats(projectFilter);
    
    if (!stats || stats.totalGenerations < 3) {
      // Недостаточно данных для прогноза
      return {
        estimatedDuration: 30000, // 30 секунд по умолчанию
        confidence: stats && stats.totalGenerations > 0 ? 'low' : 'low',
        basedOnCount: stats?.totalGenerations || 0,
      };
    }
    
    if (stats.totalGenerations < 10) {
      // Средняя уверенность
      return {
        estimatedDuration: stats.avgDuration,
        confidence: 'medium',
        basedOnCount: stats.totalGenerations,
      };
    }
    
    // Высокая уверенность
    // Используем медианное значение для устойчивости к выбросам
    const successRecords = records
      .filter(r => (projectFilter || projectId) ? r.projectId === (projectFilter || projectId) : true)
      .filter(r => r.success)
      .map(r => r.duration)
      .sort((a, b) => a - b);
    
    const median = successRecords[Math.floor(successRecords.length / 2)];
    
    return {
      estimatedDuration: median || stats.avgDuration,
      confidence: 'high',
      basedOnCount: stats.totalGenerations,
    };
  }, [getStats, records, projectId]);

  /**
   * Очищает историю для проекта
   */
  const clearHistory = useCallback((projectFilter?: string) => {
    const filterId = projectFilter || projectId;
    
    if (filterId) {
      // Удаляем только записи для конкретного проекта
      try {
        const stored = localStorage.getItem(STORAGE_KEY);
        if (stored) {
          const allRecords: GenerationRecord[] = JSON.parse(stored);
          const filtered = allRecords.filter(r => r.projectId !== filterId);
          localStorage.setItem(STORAGE_KEY, JSON.stringify(filtered));
        }
      } catch (e) {
        console.error('Не удалось очистить историю генерации:', e);
      }
      setRecords([]);
    } else {
      // Удаляем всю историю
      localStorage.removeItem(STORAGE_KEY);
      setRecords([]);
    }
  }, [projectId]);

  return {
    records,
    saveRecord,
    getStats,
    estimateDuration,
    clearHistory,
  };
}

/**
 * Форматирует длительность для отображения
 */
export function formatDuration(ms: number): string {
  if (ms < 1000) {
    return '< 1 сек';
  }
  
  const seconds = Math.round(ms / 1000);
  
  if (seconds < 60) {
    return `${seconds} сек`;
  }
  
  const minutes = Math.floor(seconds / 60);
  const remainingSeconds = seconds % 60;
  
  if (remainingSeconds === 0) {
    return `${minutes} мин`;
  }
  
  return `${minutes} мин ${remainingSeconds} сек`;
}

/**
 * Форматирует оставшееся время
 */
export function formatRemainingTime(ms: number): string {
  if (ms <= 0) {
    return 'почти готово';
  }
  
  const seconds = Math.ceil(ms / 1000);
  
  if (seconds < 60) {
    return `~${seconds} сек`;
  }
  
  const minutes = Math.ceil(seconds / 60);
  return `~${minutes} мин`;
}

export default useGenerationHistory;
