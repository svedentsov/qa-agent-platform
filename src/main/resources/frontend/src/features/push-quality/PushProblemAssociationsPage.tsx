import React, { useLayoutEffect } from 'react';
import { PushProblemAssociationsWorkspace } from './PushProblemAssociationsWorkspace';

const DESIGN_CONTRACT = `
THESIS: Make the symmetric evaluator association field the operational workspace, refusing a summary-card dashboard that hides pair denominators and evidence.
OWN-WORLD: The incumbent Push Quality dispatch room: paper-white and graphite planes, compact system type, ruled data geometry, and discrete semantic fills only where association state requires them.
STORY: Commit one comparable population, scan or rank canonical pairs, select one relationship, inspect supporting runs and rows, then open the existing row evidence.
FIRST VIEWPORT: Method and snapshot ledger lead into compact committed filters; below, a locally scrolling square matrix owns the field while an evidence-ranked rail stays docked at right and the pair inspector remains collapsed until selection.
FORM: User-specified symmetric association workbench, key user-specified-symmetric-association-workbench.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushProblemAssociationsPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushProblemAssociationsWorkspace />;
};

export default PushProblemAssociationsPage;
