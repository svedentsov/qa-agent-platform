import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { useState } from 'react';
import { PushScoreZoneActions } from './PushScoreZoneActions';
import type {
  PushScoreDecisionPolicy,
  PushScoreZoneRule,
} from './pushQualityApiContract.generated';
import {
  defaultPushScoreDecisionPolicy,
  PUSH_SCORE_QUALITY_ZONES,
  PUSH_SCORE_ZONE_ACTIONS,
  PUSH_SCORE_ZONE_SCOPES,
} from './pushProfileDecisionPolicy';

afterEach(() => cleanup());

const makePolicy = (zoneRules: PushScoreZoneRule[] = []): PushScoreDecisionPolicy => {
  const policy = defaultPushScoreDecisionPolicy();
  return zoneRules.length > 0 ? { ...policy, zoneRules } : policy;
};

const allZoneRules = (): PushScoreZoneRule[] => PUSH_SCORE_ZONE_SCOPES.flatMap((scope, scopeIndex) => (
  PUSH_SCORE_QUALITY_ZONES.map((zone, zoneIndex) => ({
    scope,
    zone,
    action: PUSH_SCORE_ZONE_ACTIONS[(scopeIndex + zoneIndex) % PUSH_SCORE_ZONE_ACTIONS.length],
  }))
));

const EditableZoneActions = ({ initialPolicy }: { initialPolicy: PushScoreDecisionPolicy }) => {
  const [policy, setPolicy] = useState(initialPolicy);
  return (
    <PushScoreZoneActions
      policy={policy}
      onChange={change => setPolicy(change)}
    />
  );
};

describe('PushScoreZoneActions', () => {
  it('renders the editable 3x3 matrix with real platform selects and changes/removes actions', () => {
    render(<EditableZoneActions initialPolicy={makePolicy(allZoneRules())} />);

    const selects = screen.getAllByRole('combobox');
    expect(selects).toHaveLength(9);

    const rowLow = screen.getByRole('combobox', {
      name: 'Итоговая оценка — красная зона',
    });
    const groupMedium = screen.getByRole('combobox', {
      name: 'Группы проверок — жёлтая зона',
    });
    expect(rowLow).toHaveProperty('value', 'WARN');
    expect(groupMedium).toHaveProperty('value', 'BLOCK');

    fireEvent.change(rowLow, { target: { value: 'BLOCK' } });
    expect(rowLow).toHaveProperty('value', 'BLOCK');
    expect(groupMedium).toHaveProperty('value', 'BLOCK');

    fireEvent.change(rowLow, { target: { value: 'NONE' } });
    expect(rowLow).toHaveProperty('value', 'NONE');
    expect(groupMedium).toHaveProperty('value', 'BLOCK');
    expect(screen.getAllByRole('combobox')).toHaveLength(9);
  });

  it('renders the same nine zone cells as read-only badges without selects', () => {
    render(<PushScoreZoneActions policy={makePolicy(allZoneRules())} />);

    expect(screen.queryAllByRole('combobox')).toHaveLength(0);
    expect(screen.getByRole('region', { name: 'Действия по цветовым зонам' })).toBeTruthy();
    expect(screen.getAllByText('Предупреждение')).toHaveLength(3);
    expect(screen.getAllByText('Требует проверки')).toHaveLength(3);
    expect(screen.getAllByText('Блокировать')).toHaveLength(3);
  });
});
