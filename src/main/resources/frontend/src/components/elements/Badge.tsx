import type { HTMLAttributes, ReactNode } from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import styles from './Badge.module.css';

export type BadgeVariant = 'default' | 'primary' | 'success' | 'warning' | 'danger' | 'info' | 'neutral';

export type BadgeSize = 'small' | 'sm' | 'md';

export interface BadgeProps extends Omit<HTMLAttributes<HTMLSpanElement>, 'children' | 'color' | 'style'> {
  children: ReactNode;
  variant?: BadgeVariant;
  size?: BadgeSize;
  /** CSP-safe custom background kept for compatibility with existing TMS badges. */
  color?: string;
}

type CustomForeground = 'dark' | 'light';

const resolveCustomForeground = (color: string): CustomForeground => {
  const hslMatch = color.match(/^hsla?\(\s*[\d.]+(?:deg)?\s*[, ]\s*[\d.]+%\s*[, ]\s*([\d.]+)%/i);
  if (hslMatch) {
    return Number(hslMatch[1]) >= 65 ? 'dark' : 'light';
  }

  const hexMatch = color.match(/^#([\da-f]{3}|[\da-f]{6})$/i);
  if (hexMatch) {
    const normalized = hexMatch[1].length === 3
      ? [...hexMatch[1]].map((character) => `${character}${character}`).join('')
      : hexMatch[1];
    const channels = [0, 2, 4].map((offset) => Number.parseInt(normalized.slice(offset, offset + 2), 16) / 255);
    const [red, green, blue] = channels.map((channel) => (
      channel <= 0.03928 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
    ));
    const luminance = (0.2126 * red) + (0.7152 * green) + (0.0722 * blue);
    return luminance >= 0.4 ? 'dark' : 'light';
  }

  // Existing callers pass pale status tints. Unknown CSS values retain that
  // established dark-foreground behavior while avoiding an inline style.
  return 'dark';
};

export const Badge = ({
  children,
  variant = 'default',
  size = 'small',
  className = '',
  color,
  ...rest
}: BadgeProps) => {
  const normalizedSize = size === 'md' ? 'md' : 'sm';
  const customColor = color?.trim() || undefined;
  const baseClassName = [styles.badge, styles[normalizedSize], className].filter(Boolean).join(' ');
  const badgeClassName = customColor
    ? cspClassName({ '--badge-custom-background': customColor }, baseClassName)
    : baseClassName;

  return (
    <span
      {...rest}
      className={badgeClassName}
      data-ui-badge="true"
      data-variant={variant}
      data-size={normalizedSize}
      data-custom-color={customColor ? 'true' : undefined}
      data-custom-foreground={customColor ? resolveCustomForeground(customColor) : undefined}
    >
      {children}
    </span>
  );
};

export default Badge;
