export const DRAFT_TESTBENCH_PATH = '/agents/test-case-draft-generator/testbench';

const DRAFT_TESTBENCH_AGENT_NAMES = new Set([
  'test-case-draft-generator',
  'test-draft',
]);

export const hasDraftTestbench = (agentName: string): boolean => DRAFT_TESTBENCH_AGENT_NAMES.has(agentName);
