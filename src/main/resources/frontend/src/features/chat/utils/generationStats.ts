import { GenerationStats, Message } from '../../../types';

export interface GenerationStatsSummary {
  totalTokens: number;
  totalDurationMs: number;
  latestModel: string | null;
  responseCount: number;
  tokensPerSecond: number | null;
}

const isPositiveNumber = (value: number | null | undefined): value is number =>
  typeof value === 'number' && Number.isFinite(value) && value > 0;

const pluralRu = (count: number, one: string, few: string, many: string) => {
  const abs = Math.abs(count);
  const mod10 = abs % 10;
  const mod100 = abs % 100;
  if (mod10 === 1 && mod100 !== 11) {
    return one;
  }
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return few;
  }
  return many;
};

export const normalizeGenerationStats = (
  stats: GenerationStats | null | undefined
): GenerationStats | undefined => {
  if (!stats) {
    return undefined;
  }

  const model = typeof stats.model === 'string' && stats.model.trim()
    ? stats.model.trim()
    : null;
  const totalTokens = isPositiveNumber(stats.totalTokens) ? stats.totalTokens : null;
  const durationMs = isPositiveNumber(stats.durationMs) ? stats.durationMs : null;
  const explicitSpeed = isPositiveNumber(stats.tokensPerSecond) ? stats.tokensPerSecond : null;
  const tokenMetricsApplicable = typeof stats.tokenMetricsApplicable === 'boolean'
    ? stats.tokenMetricsApplicable
    : totalTokens !== null;
  const tokensPerSecond = tokenMetricsApplicable && totalTokens && durationMs
    ? explicitSpeed ?? totalTokens / (durationMs / 1000)
    : null;

  if (!model && totalTokens == null && durationMs == null && tokensPerSecond == null) {
    return undefined;
  }

  return {
    model,
    totalTokens,
    durationMs,
    tokensPerSecond,
    tokenMetricsApplicable,
  };
};

export const summarizeGenerationStats = (
  items: Array<GenerationStats | null | undefined>
): GenerationStatsSummary => {
  const stats = items
    .map(normalizeGenerationStats)
    .filter((statsItem): statsItem is GenerationStats => Boolean(statsItem));

  const totalTokens = stats.reduce((sum, statsItem) => sum + (statsItem.totalTokens || 0), 0);
  const totalDurationMs = stats.reduce((sum, statsItem) => sum + (statsItem.durationMs || 0), 0);
  const latestModel = [...stats].reverse().find(statsItem => Boolean(statsItem.model))?.model ?? null;
  const tokenDurationMs = stats
    .filter(statsItem => (statsItem.totalTokens || 0) > 0)
    .reduce((sum, statsItem) => sum + (statsItem.durationMs || 0), 0);
  const tokensPerSecond = totalTokens > 0 && tokenDurationMs > 0
    ? totalTokens / (tokenDurationMs / 1000)
    : null;

  return {
    totalTokens,
    totalDurationMs,
    latestModel,
    responseCount: stats.length,
    tokensPerSecond,
  };
};

export const summarizeMessageGenerationStats = (messages: Pick<Message, 'generationStats'>[]) =>
  summarizeGenerationStats(messages.map(message => message.generationStats));

export const formatGenerationDuration = (durationMs: number | null | undefined): string | null => {
  if (!isPositiveNumber(durationMs)) {
    return null;
  }
  if (durationMs < 1000) {
    return `${durationMs.toLocaleString('ru-RU')} ms`;
  }
  return `${(durationMs / 1000).toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })} s`;
};

export const formatTokenTotal = (totalTokens: number | null | undefined): string | null => {
  if (!isPositiveNumber(totalTokens)) {
    return null;
  }
  return `${totalTokens.toLocaleString('ru-RU')} ${pluralRu(totalTokens, 'токен', 'токена', 'токенов')}`;
};

export const formatTokenSpeed = (tokensPerSecond: number | null | undefined): string | null => {
  if (!isPositiveNumber(tokensPerSecond)) {
    return null;
  }
  return `${tokensPerSecond.toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })} ток/с`;
};
