import React, { useLayoutEffect } from 'react';
import { PushQualityCalendarWorkspace } from './PushQualityCalendarWorkspace';

const DESIGN_CONTRACT = `
THESIS: The calendar is a truthful operational field: time stays spatially stable while quality, cadence, and anomalies remain distinct visual channels.
OWN-WORLD: The incumbent paper-white and graphite dispatch room, compact system type, tonal grouping, restrained structural hairlines, and semantic red, amber, and green reserved for state.
STORY: Choose a verified project and period, scan the weekly rhythm, isolate anomalous dates without collapsing time, select a day, then open the exact audit that needs investigation.
FIRST VIEWPORT: Compact filters and metric controls lead into a seven-row calendar matrix, a narrow observed-rhythm rail, and the heading of the selected-day audit ledger.
FORM: User-pinned quality-and-audit-rhythm calendar, key user-pinned-quality-audit-calendar.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushQualityCalendarPage: React.FC = () => {
  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  return <PushQualityCalendarWorkspace />;
};
