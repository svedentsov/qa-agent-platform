/**
 * Global selectable option layer (Atomic Design).
 *
 * Atoms render one option and its state metadata; the molecule composes the
 * labelled, scrollable panel used inside a Popover or another global surface.
 */
export {
  OptionMenuItem,
  OptionMenuStatePill,
} from './atoms';
export type {
  OptionMenuCountTone,
  OptionMenuItemProps,
  OptionMenuItemRole,
  OptionMenuStatePillProps,
} from './atoms';
export { OptionMenuPanel } from './molecules';
export type {
  OptionMenuOption,
  OptionMenuPanelProps,
} from './molecules';

