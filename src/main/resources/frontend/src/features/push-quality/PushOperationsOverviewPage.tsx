import React, { useLayoutEffect } from 'react';
import { PushOperationsOverviewWorkspace } from './PushOperationsOverviewWorkspace';

const DESIGN_CONTRACT = `
THESIS: Project health reads as one operational cockpit, refusing the equal KPI-card grid.
OWN-WORLD: Paper-white and graphite surfaces, neutral hairlines, compact system type, and semantic status color only.
STORY: Read the verdict, verify it against quality and readiness, then investigate every metric group without leaving the overview.
FIRST VIEWPORT: A compact toolbar and verdict band lead into a 58/42 canonical trend and readiness matrix, followed by evidence, attention, and an in-page disclosure catalog.
FORM: Focus-plus-context split cockpit, grounded structure position 6, seed b6f1d31b.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushOperationsOverviewPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushOperationsOverviewWorkspace />;
};
