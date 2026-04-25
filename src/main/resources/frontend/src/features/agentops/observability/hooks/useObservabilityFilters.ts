import { useEffect, useMemo, useState } from 'react';
import { ObservabilityGranularity, ObservabilityQuery } from '../types';

export type PeriodPreset = 'last7d' | 'last30d' | 'monthToDate' | 'custom';
export type CompareMode = 'prevPeriod' | 'none';

export interface ObservabilityFiltersState {
  periodPreset: PeriodPreset;
  customStartDate: string;
  customEndDate: string;
  compareMode: CompareMode;
  granularity: ObservabilityGranularity;
  projectId: string;
  agentGroup: string;
  model: string;
}

interface UseObservabilityFiltersOptions {
  pathname?: string;
  search?: string;
  navigate?: (path: string | null) => void;
}

export const parsePeriodPreset = (value: string | null): PeriodPreset =>
  value === 'last30d' || value === 'monthToDate' || value === 'last7d' || value === 'custom' ? value : 'last7d';

export const parseCompareMode = (value: string | null): CompareMode =>
  value === 'none' || value === 'prevPeriod' ? value : 'prevPeriod';

export const parseGranularity = (value: string | null): ObservabilityGranularity =>
  value === 'hour' || value === 'week' || value === 'day' ? value : 'day';

export const isValidProjectId = (value: string): boolean =>
  !value.trim() || /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value.trim());

export const parseStateFromSearch = (search?: string): ObservabilityFiltersState => {
  const params = new URLSearchParams(search ?? '');
  return {
    periodPreset: parsePeriodPreset(params.get('period')),
    customStartDate: params.get('start') ?? '',
    customEndDate: params.get('end') ?? '',
    compareMode: parseCompareMode(params.get('compare')),
    granularity: parseGranularity(params.get('granularity')),
    projectId: params.get('projectId') ?? '',
    agentGroup: params.get('agentGroup') ?? '',
    model: params.get('model') ?? '',
  };
};

const atStartOfDay = (date: Date): Date => {
  const copy = new Date(date);
  copy.setHours(0, 0, 0, 0);
  return copy;
};

const atEndOfDay = (date: Date): Date => {
  const copy = new Date(date);
  copy.setHours(23, 59, 59, 999);
  return copy;
};

const parseDateInputValue = (value: string): Date | null => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return null;
  }
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? null : parsed;
};

export const buildRangeByPreset = (preset: PeriodPreset): { start: Date; end: Date } => {
  const end = new Date();
  if (preset === 'last30d') {
    const start = new Date(end);
    start.setDate(end.getDate() - 30);
    return { start, end };
  }
  if (preset === 'monthToDate') {
    const start = atStartOfDay(new Date(end.getFullYear(), end.getMonth(), 1));
    return { start, end };
  }
  const start = new Date(end);
  start.setDate(end.getDate() - 7);
  return { start, end };
};

const buildRangeFromState = (state: ObservabilityFiltersState): { start: Date; end: Date } => {
  if (state.periodPreset !== 'custom') {
    return buildRangeByPreset(state.periodPreset);
  }
  const startParsed = parseDateInputValue(state.customStartDate);
  const endParsed = parseDateInputValue(state.customEndDate);
  if (!startParsed || !endParsed || startParsed.getTime() > endParsed.getTime()) {
    return buildRangeByPreset('last7d');
  }
  return {
    start: atStartOfDay(startParsed),
    end: atEndOfDay(endParsed),
  };
};

export const buildQueryFromFiltersState = (state: ObservabilityFiltersState): ObservabilityQuery => {
  const { start, end } = buildRangeFromState(state);
  const response: ObservabilityQuery = {
    start: start.toISOString(),
    end: end.toISOString(),
    granularity: state.granularity,
  };

  const projectId = state.projectId.trim();
  const agentGroup = state.agentGroup.trim();
  const model = state.model.trim();
  if (projectId && isValidProjectId(projectId)) {
    response.projectId = projectId;
  }
  if (agentGroup) {
    response.agentGroup = agentGroup;
  }
  if (model) {
    response.model = model;
  }

  if (state.compareMode === 'prevPeriod') {
    const rangeMs = end.getTime() - start.getTime();
    const compareEnd = new Date(start);
    const compareStart = new Date(start.getTime() - rangeMs);
    response.compareStart = compareStart.toISOString();
    response.compareEnd = compareEnd.toISOString();
  }

  return response;
};

export const useObservabilityFilters = (options?: UseObservabilityFiltersOptions) => {
  const pathname = options?.pathname;
  const search = options?.search;
  const navigate = options?.navigate;
  const parsed = useMemo(() => parseStateFromSearch(search), [search]);

  const [periodPreset, setPeriodPreset] = useState<PeriodPreset>(parsed.periodPreset);
  const [customStartDate, setCustomStartDate] = useState<string>(parsed.customStartDate);
  const [customEndDate, setCustomEndDate] = useState<string>(parsed.customEndDate);
  const [compareMode, setCompareMode] = useState<CompareMode>(parsed.compareMode);
  const [granularity, setGranularity] = useState<ObservabilityGranularity>(parsed.granularity);
  const [projectId, setProjectId] = useState<string>(parsed.projectId);
  const [agentGroup, setAgentGroup] = useState<string>(parsed.agentGroup);
  const [model, setModel] = useState<string>(parsed.model);

  useEffect(() => {
    setPeriodPreset(parsed.periodPreset);
    setCustomStartDate(parsed.customStartDate);
    setCustomEndDate(parsed.customEndDate);
    setCompareMode(parsed.compareMode);
    setGranularity(parsed.granularity);
    setProjectId(parsed.projectId);
    setAgentGroup(parsed.agentGroup);
    setModel(parsed.model);
  }, [
    parsed.agentGroup,
    parsed.compareMode,
    parsed.customEndDate,
    parsed.customStartDate,
    parsed.granularity,
    parsed.model,
    parsed.periodPreset,
    parsed.projectId,
  ]);

  useEffect(() => {
    if (!navigate || !pathname) {
      return;
    }
    const currentSearch = search ?? '';
    const params = new URLSearchParams(currentSearch);
    params.set('period', periodPreset);
    if (periodPreset === 'custom') {
      if (customStartDate) {
        params.set('start', customStartDate);
      } else {
        params.delete('start');
      }
      if (customEndDate) {
        params.set('end', customEndDate);
      } else {
        params.delete('end');
      }
    } else {
      params.delete('start');
      params.delete('end');
    }
    params.set('compare', compareMode);
    params.set('granularity', granularity);
    if (projectId.trim()) {
      params.set('projectId', projectId.trim());
    } else {
      params.delete('projectId');
    }
    if (agentGroup.trim()) {
      params.set('agentGroup', agentGroup.trim());
    } else {
      params.delete('agentGroup');
    }
    if (model.trim()) {
      params.set('model', model.trim());
    } else {
      params.delete('model');
    }
    const nextSearch = params.toString();
    const normalizedCurrent = currentSearch.startsWith('?') ? currentSearch.slice(1) : currentSearch;
    if (normalizedCurrent !== nextSearch) {
      navigate(`${pathname}?${nextSearch}`);
    }
  }, [
    agentGroup,
    compareMode,
    customEndDate,
    customStartDate,
    granularity,
    model,
    navigate,
    pathname,
    periodPreset,
    projectId,
    search,
  ]);

  const query = useMemo<ObservabilityQuery>(() => {
    return buildQueryFromFiltersState({
      periodPreset,
      customStartDate,
      customEndDate,
      compareMode,
      granularity,
      projectId,
      agentGroup,
      model,
    });
  }, [agentGroup, compareMode, customEndDate, customStartDate, granularity, model, periodPreset, projectId]);

  return {
    state: {
      periodPreset,
      customStartDate,
      customEndDate,
      compareMode,
      granularity,
      projectId,
      agentGroup,
      model,
    },
    query,
    setPeriodPreset,
    setCustomStartDate,
    setCustomEndDate,
    setCompareMode,
    setGranularity,
    setProjectId,
    setAgentGroup,
    setModel,
  };
};
