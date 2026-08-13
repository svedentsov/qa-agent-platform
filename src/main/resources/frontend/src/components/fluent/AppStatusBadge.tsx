import type { ReactElement, ReactNode } from 'react';
import { Badge, type BadgeProps } from '@fluentui/react-components';

export type AppStatusTone = 'neutral' | 'brand' | 'success' | 'warning' | 'danger' | 'informative';

const toneToColor: Record<AppStatusTone, BadgeProps['color']> = {
  neutral: 'subtle',
  brand: 'brand',
  success: 'success',
  warning: 'warning',
  danger: 'danger',
  informative: 'informative',
};

interface AppStatusBadgeProps {
  children: ReactNode;
  tone?: AppStatusTone;
  icon?: ReactElement;
  title?: string;
}

export const AppStatusBadge = ({
  children,
  tone = 'neutral',
  icon,
  title,
}: AppStatusBadgeProps) => (
  <Badge
    appearance="tint"
    color={toneToColor[tone]}
    data-app-status-badge="true"
    data-tone={tone}
    icon={icon}
    title={title}
  >
    {children}
  </Badge>
);
