import React, { useLayoutEffect } from 'react';
import { PushQualityEfficiencyWorkspace } from './PushQualityEfficiencyWorkspace';

export const PUSH_QUALITY_EFFICIENCY_DESIGN_CONTRACT = `
THESIS: Quality and audit price stay side by side but never collapse into one opaque efficiency score; the screen refuses a cost dashboard that can make weak evidence look attractive.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, compact Segoe UI, ruled data geometry, thin hairlines, and semantic green, amber, and red reserved for measured state.
STORY: Filter a comparable run window, read quality and price independently, relate group movement to cost per evaluated row, isolate an evaluator pattern, then open the source audit or row evidence.
FIRST VIEWPORT: A dense filter rail and split quality/price ledger lead to a synchronized six-group heatmap and scatterplot; quick views, evaluator efficiency, and aggregate detail complete the same working canvas.
FORM: User-pinned quality-versus-cost-and-time workspace, key user-pinned-quality-cost-time.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityEfficiencyPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(PUSH_QUALITY_EFFICIENCY_DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityEfficiencyWorkspace />;
};

export default PushQualityEfficiencyPage;
