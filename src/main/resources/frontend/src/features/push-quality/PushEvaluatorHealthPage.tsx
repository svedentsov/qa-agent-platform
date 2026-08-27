import React, { useLayoutEffect } from 'react';
import { PushEvaluatorHealthWorkspace } from './PushEvaluatorHealthWorkspace';

const DESIGN_CONTRACT = `
THESIS: An evaluator-by-run observability wall exposes regressions, incomplete coverage, and version breaks before aggregate quality hides them.
OWN-WORLD: The incumbent operational dispatch room: paper-white and graphite surfaces, compact system type, neutral hairlines, and semantic color used only for health.
STORY: Set the window and lens, scan the health counts and six-group context, locate a weak evaluator, pin a run, then inspect its reliability and evidence.
FIRST VIEWPORT: Compact filters and one shared health strip lead into the full-width matrix; the selected evaluator opens a six-part reliability panel with a 288px run rail below.
FORM: User-pinned evaluator health observability matrix, key user-pinned-evaluator-health-matrix.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushEvaluatorHealthPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushEvaluatorHealthWorkspace />;
};

export default PushEvaluatorHealthPage;
