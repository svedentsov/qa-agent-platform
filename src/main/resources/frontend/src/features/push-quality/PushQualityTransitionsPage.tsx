import React, { useLayoutEffect } from 'react';
import { PushQualityTransitionsWorkspace } from './PushQualityTransitionsWorkspace';

const DESIGN_CONTRACT = `
THESIS: A baseline-to-candidate transition matrix exposes which exact rows improved, regressed, stayed stable, or could not be matched; the screen refuses aggregate deltas without lineage.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, ruled matrix geometry, compact system type, and semantic green, amber, red, or hatch only when state is also named.
STORY: Select two full batch audits, wait for server comparability, scan the matrix and matching states, then open one transition and inspect its stable-row evidence.
FIRST VIEWPORT: Searchable run selectors and a compatibility rail lead to a large semantic matrix; an impact ledger stays at right, while selected rows and lazy evidence continue directly below.
FORM: User-pinned baseline-candidate transition matrix, key user-pinned-baseline-candidate-transition-matrix.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityTransitionsPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityTransitionsWorkspace />;
};
