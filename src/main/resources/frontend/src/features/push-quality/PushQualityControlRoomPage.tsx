import React, { useLayoutEffect } from 'react';
import { PushQualityControlRoomWorkspace } from './PushQualityControlRoomWorkspace';

const DESIGN_CONTRACT = `
THESIS: Balance trend, trust, and action in one dispatch view so a high average cannot hide regressions, coverage loss, or release-stopping verdicts.
OWN-WORLD: The incumbent operational dispatch room: paper-white and graphite surfaces, compact system type, neutral hairlines, and semantic color reserved for quality state.
STORY: Filter a comparable audit window, read the quality balance, locate a changed group-by-run cell, inspect regressed checks and affected rows, then open the source audit or evaluator.
FIRST VIEWPORT: Compact filters and one KPI band lead into a six-group heatmap; ranked changes sit at its right, worsening checks anchor the lower canvas, and a selected cell opens a non-modal evidence drawer.
FORM: User-pinned balanced quality control room, key user-pinned-balanced-quality-control-room.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityControlRoomPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityControlRoomWorkspace />;
};

export default PushQualityControlRoomPage;
