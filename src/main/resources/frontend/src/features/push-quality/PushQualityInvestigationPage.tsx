import React, { useLayoutEffect } from 'react';
import { PushQualityInvestigationWorkspace } from './PushQualityInvestigationWorkspace';

const DESIGN_CONTRACT = `
THESIS: Linked investigation carries the auditor from run history to exact evidence and refuses a disconnected dashboard or a wall of cards.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, compact system type, tonal grouping, restrained structural hairlines, and semantic color reserved for state.
STORY: Filter, compare, isolate an anomaly, locate it in the hierarchy matrix, choose an affected evaluator result, then verify its evidence and lineage.
FIRST VIEWPORT: A compact command bar and deterministic change summary lead into the timeline and hierarchy matrix with an anomaly feed; affected rows follow below and evidence appears only for an exact result.
FORM: User-pinned linked investigation workbench, key user-pinned-quality-investigation-workbench.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityInvestigationPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityInvestigationWorkspace />;
};
