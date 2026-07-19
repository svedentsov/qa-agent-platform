import { readFileSync } from 'node:fs';

export type MockedAgentModeScenario = {
  id: string;
  block: string;
  title: string;
  steps: string;
  expectedResult: string;
  automationTier: 'ui-contract-mocked';
  status: 'automated';
  signals: string[];
};

type ScenarioBlockContract = {
  first: number;
  last: number;
  block: string;
  subject: string;
  signals: string[];
};

type ScenarioSignalOverride = {
  scenario: number;
  signals: string[];
};

type AgentModeUiContractDefinition = {
  schemaVersion: number;
  suiteKind: 'ui-contract-mocked';
  minimumRequiredScenarios: number;
  scenarioCount: number;
  automationTier: 'ui-contract-mocked';
  status: 'automated';
  blocks: ScenarioBlockContract[];
  signalOverrides: ScenarioSignalOverride[];
};

const contract = JSON.parse(
  readFileSync(new URL('./agent-mode-ui-contract.json', import.meta.url), 'utf-8'),
) as AgentModeUiContractDefinition;

const assertValidContract = (definition: AgentModeUiContractDefinition): void => {
  if (
    definition.schemaVersion !== 1 ||
    definition.suiteKind !== 'ui-contract-mocked' ||
    definition.automationTier !== 'ui-contract-mocked' ||
    definition.status !== 'automated' ||
    definition.minimumRequiredScenarios < 100 ||
    definition.scenarioCount < definition.minimumRequiredScenarios ||
    definition.blocks.length === 0
  ) {
    throw new Error('Invalid mocked agent-mode UI contract header.');
  }

  let expectedFirst = 1;
  for (const block of definition.blocks) {
    if (
      block.first !== expectedFirst ||
      block.last < block.first ||
      block.block.trim().length === 0 ||
      block.subject.trim().length === 0 ||
      block.signals.length === 0
    ) {
      throw new Error(`Invalid mocked agent-mode UI contract block starting at ${block.first}.`);
    }
    expectedFirst = block.last + 1;
  }
  if (expectedFirst !== definition.scenarioCount + 1) {
    throw new Error('Mocked agent-mode UI contract blocks must cover every scenario exactly once.');
  }

  const overriddenScenarios = new Set<number>();
  for (const override of definition.signalOverrides) {
    if (
      override.scenario < 1 ||
      override.scenario > definition.scenarioCount ||
      override.signals.length === 0 ||
      overriddenScenarios.has(override.scenario)
    ) {
      throw new Error(`Invalid signal override for mocked scenario ${override.scenario}.`);
    }
    overriddenScenarios.add(override.scenario);
  }
};

assertValidContract(contract);

const signalOverrides = new Map(contract.signalOverrides.map(({ scenario, signals }) => [scenario, signals]));

const scenarios = contract.blocks.flatMap(({ first, last, block, subject, signals: blockSignals }) =>
  Array.from({ length: last - first + 1 }, (_, offset): MockedAgentModeScenario => {
    const scenarioNumber = first + offset;
    const ordinal = String(scenarioNumber).padStart(3, '0');
    const id = `E2E-${ordinal}`;
    const signals = signalOverrides.get(scenarioNumber) ?? blockSignals;

    return {
      id,
      block,
      title: `${subject} contract ${ordinal}`,
      steps: `Open chat in AGENT mode and submit the mocked UI contract payload for ${id}.`,
      expectedResult: `The canned response is rendered with ${signals.join(' and ')} UI evidence.`,
      automationTier: contract.automationTier,
      status: contract.status,
      signals,
    };
  }),
);

/**
 * Repository-local contract for the route-mocked Playwright suite.
 *
 * It verifies frontend rendering against deterministic HTTP/SSE fixtures. It is
 * deliberately not evidence that the backend, storage, retrieval, or LLM works.
 * Real runtime acceptance lives under e2e-real/playwright.real.config.ts.
 */
export const agentModeMockedUiContract = {
  schemaVersion: contract.schemaVersion,
  suiteKind: contract.suiteKind,
  minimumRequiredScenarios: contract.minimumRequiredScenarios,
  scenarioCount: scenarios.length,
  scenarios,
};
