import type { PushEvaluationHistoryItem } from './types';

export const PUSH_HISTORY_LLM_TELEMETRY_FIXTURE = {
  inputTokens: 1200,
  outputTokens: 642,
  totalTokens: 1842,
  llmCallCount: 3,
  llmAverageLatencyMillis: 800,
  llmTimingCallCount: 3,
  llmAverageInputProcessingMillis: 200,
  llmAverageOutputProcessingMillis: 600,
  llmAverageInputTokensPerSecond: 2_000,
  llmAverageOutputTokensPerSecond: 356.7,
  llmLifecycleTimingCallCount: 3,
  llmAverageProviderTotalMillis: 1_050,
  llmAverageProviderLoadMillis: 50,
  llmMaximumProviderLoadMillis: 120,
  llmAverageEffectiveInputMillis: 450,
  llmAverageWarmInputMillis: 400,
  llmEffectiveInputTokensPerSecond: 888.9,
  llmWarmInputTokensPerSecond: 1_000,
} satisfies Partial<PushEvaluationHistoryItem>;
