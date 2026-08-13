const normalizeTooltipText = (value: string): string =>
  value.replace(/\s+/g, ' ').trim();

export const applyTableCellTooltip = (cell: HTMLElement): void => {
  if (
    cell.dataset.tableCellTooltipDisabled === 'true'
    || cell.querySelector('[data-table-cell-tooltip-owner="true"]')
  ) {
    cell.removeAttribute('title');
    return;
  }

  const titledElement = cell.querySelector<HTMLElement>('[title]');
  const tooltipText = normalizeTooltipText(
    titledElement?.getAttribute('title')
      ?? cell.textContent
      ?? '',
  );

  if (!tooltipText || tooltipText === '—') {
    cell.removeAttribute('title');
    return;
  }

  cell.title = tooltipText;
};
