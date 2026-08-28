import React, { useLayoutEffect } from 'react';
import { PushQualityDynamicsWorkspace } from './PushQualityDynamicsWorkspace';

const DESIGN_CONTRACT = `
THESIS: Six synchronized group lanes are the operational overview; the screen refuses a KPI-card dashboard that hides movement inside averages.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, compact system type, ruled data geometry, neutral hairlines, and semantic red, amber, and green only for quality state.
STORY: Choose a comparable audit window, rank six groups, scan their aligned trajectories and run heat, expand the weakest group, then pin a run and open its audit.
FIRST VIEWPORT: Filters and one run ledger lead into a regression rail, six stacked 16-point small multiples with heat and status counts, an expanded check table, and a pinned-run rail.
FORM: User-pinned six-group small-multiples overview, key user-pinned-six-group-small-multiples.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityDynamicsPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityDynamicsWorkspace />;
};
