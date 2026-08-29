import type { LucideProps } from 'lucide-react';
import { semanticIconMap, type SemanticIconName } from './semanticIconRegistry';

export const APP_ICON_SIZES = Object.freeze([16, 20, 24] as const);

export type AppIconSize = (typeof APP_ICON_SIZES)[number];

export const APP_ICON_DEFAULT_SIZE: AppIconSize = 20;
export const APP_ICON_STROKE_WIDTH = 2;

type ControlledSvgProp =
  | 'absoluteStrokeWidth'
  | 'aria-hidden'
  | 'aria-label'
  | 'aria-labelledby'
  | 'children'
  | 'focusable'
  | 'height'
  | 'role'
  | 'size'
  | 'strokeWidth'
  | 'style'
  | 'tabIndex'
  | 'title'
  | 'width';

export interface AppIconProps extends Omit<LucideProps, ControlledSvgProp> {
  name: SemanticIconName;
  size?: AppIconSize;
  /** Visible SVG title and fallback accessible name. */
  title?: string;
  /** Accessible name for a meaningful icon. Overrides title for assistive technology. */
  'aria-label'?: string;
}

/**
 * Platform UI icon primitive.
 *
 * Icons are decorative by default. Add `title` or `aria-label` only when the
 * icon conveys information that is not already present in adjacent text.
 */
export function AppIcon({
  name,
  size = APP_ICON_DEFAULT_SIZE,
  title,
  'aria-label': ariaLabel,
  ...svgProps
}: AppIconProps) {
  const Icon = semanticIconMap[name];
  const accessibleName = ariaLabel ?? title;
  const isDecorative = !accessibleName;

  return (
    <Icon
      {...svgProps}
      size={size}
      strokeWidth={APP_ICON_STROKE_WIDTH}
      absoluteStrokeWidth
      focusable="false"
      aria-hidden={isDecorative ? true : undefined}
      aria-label={accessibleName}
      role={isDecorative ? undefined : 'img'}
    >
      {title ? <title>{title}</title> : null}
    </Icon>
  );
}
