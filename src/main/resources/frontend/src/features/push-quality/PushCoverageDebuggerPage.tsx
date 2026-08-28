import React, { useLayoutEffect } from 'react';
import { PushCoverageDebuggerWorkspace } from './PushCoverageDebuggerWorkspace';

const DESIGN_CONTRACT = `
THESIS: Make every denominator transformation auditable so a high score never hides missing, failed, or excluded work.
OWN-WORLD: The incumbent operational dispatch room: paper-white and graphite surfaces, compact system type, neutral hairlines, and semantic color reserved for trust state.
STORY: Select a run and comparison, verify score integrity, trace formula and evaluator denominators, locate a missing cell, then open its row evidence.
FIRST VIEWPORT: A compact run strip and trust verdict lead directly into two denominator flows; formula groups and evaluator coverage anchor the upper canvas, with the missingness matrix below.
FORM: User-pinned coverage denominator debugger, key user-pinned-coverage-denominator-debugger.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushCoverageDebuggerPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushCoverageDebuggerWorkspace />;
};

export default PushCoverageDebuggerPage;
