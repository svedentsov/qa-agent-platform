import React, { useLayoutEffect } from 'react';
import { PushQualityRegressionWorkspace } from './PushQualityRegressionWorkspace';

export const PUSH_QUALITY_REGRESSION_DESIGN_CONTRACT = `
THESIS: A baseline/candidate comparison sheet makes every regression traceable; it refuses a KPI-card dashboard where a high score can erase verdict changes or incompatible populations.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, compact Segoe UI, ruled data geometry, eight-pixel rhythm, thin hairlines, and restrained semantic green, amber, red, and blue.
STORY: Select two audits, verify pair and metric comparability, read the signed change, isolate regressed evaluators, choose an affected row, then open its audit evidence.
FIRST VIEWPORT: Pair selectors and a compatibility rail lead into baseline/delta/candidate ledgers, a truthful contribution chart, the evaluator heat table, ranked changes, and a docked detail inspector.
FORM: User-pinned baseline regression center, key user-pinned-baseline-regression-center.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityRegressionPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(PUSH_QUALITY_REGRESSION_DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityRegressionWorkspace />;
};

export default PushQualityRegressionPage;
