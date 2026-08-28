import React, { useLayoutEffect } from 'react';
import { PushQualityStabilityWorkspace } from './PushQualityStabilityWorkspace';

const DESIGN_CONTRACT = `
THESIS: I-MR control charts separate routine variation from sustained process signals; the screen refuses an average-only dashboard that hides instability.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, compact system type, ruled measurement geometry, a blue observation trace, graphite moving range, and semantic color only for diagnostic state.
STORY: Choose a metric and a server-owned comparability segment, read control limits and investigation signals, verify coverage and execution, then open the affected audit.
FIRST VIEWPORT: Compact filters and one process ledger lead to stacked I and MR charts with run markers and two denominator strips; a persistent investigation rail explains every signal.
FORM: User-pinned statistical process stability map, key user-pinned-statistical-process-stability.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityStabilityPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityStabilityWorkspace />;
};
