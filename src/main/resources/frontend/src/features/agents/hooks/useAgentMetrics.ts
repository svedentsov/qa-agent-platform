// React hook for agent metrics (polling-based)
import { useEffect, useState, useCallback, useRef } from 'react';
import { AgentMetricsSummary, CostMetricsDto, AgentExecutionEvent, AlertListResponse, AlertDto } from '../types';
import { agentMetricsApi } from '../api/agentMetricsApi';

interface UseAgentMetricsOptions {
  enabled?: boolean;
  pollInterval?: number; // in milliseconds
  start?: string;
  end?: string;
  granularity?: string;
}

interface UseAgentMetricsResult {
  summary: AgentMetricsSummary | null;
  costMetrics: CostMetricsDto | null;
  activeExecutions: AgentExecutionEvent[];
  alerts: AlertListResponse | null;
  isLoading: boolean;
  error: Error | null;
  refetch: () => void;
}

// Helper to get default time range (last 24 hours)
const getDefaultTimeRange = () => {
  const end = new Date();
  const start = new Date(end.getTime() - 24 * 60 * 60 * 1000);
  return {
    start: start.toISOString(),
    end: end.toISOString(),
  };
};

export const useAgentMetrics = (
  options: UseAgentMetricsOptions = {}
): UseAgentMetricsResult => {
  const {
    enabled = true,
    pollInterval = 30000, // 30 seconds default
    start: initialStart,
    end: initialEnd,
    granularity = 'daily',
  } = options;

  const [summary, setSummary] = useState<AgentMetricsSummary | null>(null);
  const [costMetrics, setCostMetrics] = useState<CostMetricsDto | null>(null);
  const [activeExecutions, setActiveExecutions] = useState<AgentExecutionEvent[]>([]);
  const [alerts, setAlerts] = useState<AlertListResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<Error | null>(null);

  const intervalRef = useRef<NodeJS.Timeout | null>(null);
  const { start, end } = getDefaultTimeRange();

  const fetchData = useCallback(async () => {
    if (!enabled) return;

    try {
      setError(null);
      
      // Parallel fetch for efficiency
      const [summaryData, costData, executionsData, alertsData] = await Promise.all([
        agentMetricsApi.getMetricsSummary(initialStart || start, initialEnd || end, granularity),
        agentMetricsApi.getCostMetrics(initialStart || start, initialEnd || end),
        agentMetricsApi.getActiveExecutions(),
        agentMetricsApi.getAlerts({ status: 'ACTIVE', limit: 50 }),
      ]);

      setSummary(summaryData);
      setCostMetrics(costData);
      setActiveExecutions(executionsData);
      setAlerts(alertsData);
    } catch (e) {
      setError(e as Error);
      console.error('Failed to fetch agent metrics:', e);
    } finally {
      setIsLoading(false);
    }
  }, [enabled, initialStart, initialEnd, start, end, granularity]);

  const refetch = useCallback(() => {
    setIsLoading(true);
    fetchData();
  }, [fetchData]);

  // Initial fetch and polling
  useEffect(() => {
    if (enabled) {
      fetchData();

      // Set up polling
      intervalRef.current = setInterval(fetchData, pollInterval);
    }

    return () => {
      if (intervalRef.current) {
        clearInterval(intervalRef.current);
      }
    };
  }, [enabled, pollInterval, fetchData]);

  return {
    summary,
    costMetrics,
    activeExecutions,
    alerts,
    isLoading,
    error,
    refetch,
  };
};

// Hook specifically for alerts
interface UseAlertsOptions {
  enabled?: boolean;
  pollInterval?: number;
  status?: string;
  severity?: string;
  agentId?: string;
}

interface UseAlertsResult {
  alerts: AlertDto[];
  stats: { active: number; critical: number; warning: number } | null;
  isLoading: boolean;
  error: Error | null;
  acknowledgeAlert: (alertId: string) => Promise<void>;
  resolveAlert: (alertId: string) => Promise<void>;
  refetch: () => void;
}

export const useAlerts = (options: UseAlertsOptions = {}): UseAlertsResult => {
  const {
    enabled = true,
    pollInterval = 30000,
    status,
    severity,
    agentId,
  } = options;

  const [alerts, setAlerts] = useState<AlertDto[]>([]);
  const [stats, setStats] = useState<{ active: number; critical: number; warning: number } | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<Error | null>(null);

  const intervalRef = useRef<NodeJS.Timeout | null>(null);

  const fetchData = useCallback(async () => {
    if (!enabled) return;

    try {
      setError(null);
      
      const [alertsData, statsData] = await Promise.all([
        agentMetricsApi.getAlerts({ status, severity, agentId, limit: 100 }),
        agentMetricsApi.getAlertStats() as Promise<{ active: number; critical: number; warning: number }>,
      ]);

      setAlerts(alertsData.alerts);
      setStats({
        active: alertsData.activeCount,
        critical: alertsData.criticalCount,
        warning: alertsData.warningCount,
      });
    } catch (e) {
      setError(e as Error);
    } finally {
      setIsLoading(false);
    }
  }, [enabled, status, severity, agentId]);

  const acknowledgeAlert = useCallback(async (alertId: string) => {
    await agentMetricsApi.acknowledgeAlert(alertId);
    fetchData();
  }, [fetchData]);

  const resolveAlert = useCallback(async (alertId: string) => {
    await agentMetricsApi.resolveAlert(alertId);
    fetchData();
  }, [fetchData]);

  useEffect(() => {
    if (enabled) {
      fetchData();
      intervalRef.current = setInterval(fetchData, pollInterval);
    }

    return () => {
      if (intervalRef.current) {
        clearInterval(intervalRef.current);
      }
    };
  }, [enabled, pollInterval, fetchData]);

  return {
    alerts,
    stats,
    isLoading,
    error,
    acknowledgeAlert,
    resolveAlert,
    refetch: fetchData,
  };
};

export default useAgentMetrics;
