import React, { useLayoutEffect } from 'react';
import { PushAuditTriageWorkspace } from './PushAuditTriageWorkspace';

const DESIGN_CONTRACT = `
THESIS: Make every push row and frozen evaluator intersection directly scannable, so triage begins from evidence-bearing cells instead of aggregate cards.
OWN-WORLD: The incumbent operational dispatch room: paper-white and graphite planes, compact system type, ruled data geometry, and semantic color reserved for quality state.
STORY: Confirm the audit population, narrow the current row page, scan row-by-check outcomes, select one suspicious cell, inspect its exact evidence, then open the source row or evaluator context.
FIRST VIEWPORT: A compact run ledger and page-scoped filter rail precede a locally scrolling two-level heatmap; the selected-cell evidence rail is docked without stealing the matrix before selection.
FORM: User-requested row-by-evaluator triage heatmap, key push-row-triage-heatmap-v1.
FINISH: independent finish-review SHIP; canonical surface contract recorded in DESIGN.md
`.trim();

export const PushAuditTriagePage: React.FC<{ runId: string }> = ({ runId }) => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushAuditTriageWorkspace runId={runId} />;
};

export default PushAuditTriagePage;
