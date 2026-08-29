import { forwardRef } from 'react';
import type { ButtonHTMLAttributes } from 'react';

export interface SemanticButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  'data-button-height'?: string;
}

/**
 * Unstyled button primitive for composite widgets whose grid/tree/tab geometry
 * must be owned by the parent component instead of the standard 32 px button.
 */
export const SemanticButton = forwardRef<HTMLButtonElement, SemanticButtonProps>(({
  type = 'button',
  'data-button-height': dataButtonHeight,
  ...props
}, ref) => (
  <button
    {...props}
    ref={ref}
    type={type}
    data-button-height={dataButtonHeight ?? 'auto'}
  />
));

SemanticButton.displayName = 'SemanticButton';

export default SemanticButton;
