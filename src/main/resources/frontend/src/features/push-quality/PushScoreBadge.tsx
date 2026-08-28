import type { HTMLAttributes } from 'react';
import {
  TableScoreBadge,
  type TableScoreTone,
} from '../../components/table';
import {
  formatPushScoreBadge,
  pushScoreTone,
} from './pushQualityFormatting';

export interface PushScoreBadgeProps
  extends Omit<HTMLAttributes<HTMLSpanElement>, 'children'> {
  value: number | null | undefined;
  fallback?: string;
}

export const PushScoreBadge = ({
  value,
  fallback = 'N/A',
  ...props
}: PushScoreBadgeProps) => {
  const tone: TableScoreTone = pushScoreTone(value);
  return (
    <TableScoreBadge {...props} tone={tone}>
      {formatPushScoreBadge(value, fallback)}
    </TableScoreBadge>
  );
};

export default PushScoreBadge;
