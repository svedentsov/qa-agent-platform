import React, {
  createContext,
  forwardRef,
  isValidElement,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type ComponentProps,
  type ElementType,
  type HTMLAttributes,
  type ReactElement,
  type ReactNode,
  type SyntheticEvent,
} from 'react';
import {
  Button,
  Checkbox as PlatformCheckbox,
  FeedbackBanner,
  Field as PlatformField,
  Input as PlatformInput,
  SearchInput as PlatformSearchInput,
  Select as PlatformSelect,
  Tabs as PlatformTabs,
  Textarea as PlatformTextarea,
} from '../../../../components';
import type { SelectOption } from '../../../../components';
import styles from './GovernanceControls.module.css';

export { Button };

type ValueChangeData = { value: string };
type CheckedChangeData = { checked: boolean };
type SliderChangeData = { value: number };

type DualChangeHandler<E, D> = ((event: E, data: D) => void) | ((event: E) => void);

const notifyChange = <E, D>(handler: DualChangeHandler<E, D> | undefined, event: E, data: D): void => {
  if (handler) {
    (handler as (event: E, data: D) => void)(event, data);
  }
};

export interface InputProps extends Omit<ComponentProps<typeof PlatformInput>, 'onChange' | 'size'> {
  onChange?: DualChangeHandler<ChangeEvent<HTMLInputElement>, ValueChangeData>;
  size?: 'small' | 'medium' | 'large';
}

export const Input = forwardRef<HTMLInputElement, InputProps>(({ onChange, size, ...props }, ref) => (
  <PlatformInput
    {...props}
    ref={ref}
    inputSize={size}
    onChange={(event) => notifyChange(onChange, event, { value: event.currentTarget.value })}
  />
));
Input.displayName = 'GovernanceInput';

export interface SearchBoxProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'size' | 'type'> {
  onChange?: DualChangeHandler<ChangeEvent<HTMLInputElement>, ValueChangeData>;
  size?: 'small' | 'medium';
}

export const SearchBox = forwardRef<HTMLInputElement, SearchBoxProps>(({
  value,
  defaultValue,
  onChange,
  className,
  size = 'small',
  ...props
}, ref) => {
  const resolvedValue = String(value ?? defaultValue ?? '');
  return (
    <PlatformSearchInput
      {...props}
      ref={ref}
      value={resolvedValue}
      size={size === 'medium' ? 'default' : 'small'}
      wrapperClassName={className}
      onChange={(nextValue) => {
        const event = {
          currentTarget: { value: nextValue },
          target: { value: nextValue },
        } as ChangeEvent<HTMLInputElement>;
        notifyChange(onChange, event, { value: nextValue });
      }}
    />
  );
});
SearchBox.displayName = 'GovernanceSearchBox';

type OptionElementProps = {
  value?: string | number;
  disabled?: boolean;
  children?: ReactNode;
};

const optionLabel = (value: ReactNode): string => {
  if (value === null || value === undefined || typeof value === 'boolean') return '';
  if (typeof value === 'string' || typeof value === 'number') return String(value);
  if (Array.isArray(value)) return value.map(optionLabel).join('');
  if (isValidElement<{ children?: ReactNode }>(value)) return optionLabel(value.props.children);
  return '';
};

const optionsFromChildren = (children: ReactNode): SelectOption[] => React.Children.toArray(children)
  .flatMap((child) => {
    if (!isValidElement<OptionElementProps>(child)) return [];
    if (child.type === React.Fragment) return optionsFromChildren(child.props.children);
    if (child.type !== 'option') return [];
    return [{
      value: String(child.props.value ?? ''),
      label: optionLabel(child.props.children),
      disabled: child.props.disabled,
    }];
  });

export interface SelectProps extends Omit<ComponentProps<typeof PlatformSelect>, 'children' | 'onChange' | 'options' | 'size'> {
  children?: ReactNode;
  options?: readonly SelectOption[];
  onChange?: DualChangeHandler<ChangeEvent<HTMLSelectElement>, ValueChangeData>;
  size?: 'small' | 'medium' | 'large';
}

export const Select = forwardRef<HTMLSelectElement, SelectProps>(({
  children,
  options,
  onChange,
  size,
  ...props
}, ref) => {
  const resolvedOptions = useMemo(
    () => options ? Array.from(options) : optionsFromChildren(children),
    [children, options],
  );
  return (
    <PlatformSelect
      {...props}
      ref={ref}
      options={resolvedOptions}
      selectSize={size}
      onChange={(event) => notifyChange(onChange, event, { value: event.currentTarget.value })}
    />
  );
});
Select.displayName = 'GovernanceSelect';

export interface CheckboxProps extends Omit<ComponentProps<typeof PlatformCheckbox>, 'label' | 'onChange'> {
  label?: ReactNode;
  onChange?: DualChangeHandler<ChangeEvent<HTMLInputElement>, CheckedChangeData>;
}

export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(({
  children,
  label,
  onChange,
  ...props
}, ref) => (
  <PlatformCheckbox
    {...props}
    ref={ref}
    onChange={(event) => notifyChange(onChange, event, { checked: event.currentTarget.checked })}
  >
    {label ?? children}
  </PlatformCheckbox>
));
Checkbox.displayName = 'GovernanceCheckbox';

export interface TextareaProps extends Omit<ComponentProps<typeof PlatformTextarea>, 'onChange'> {
  resize?: 'none' | 'horizontal' | 'vertical' | 'both';
  onChange?: DualChangeHandler<ChangeEvent<HTMLTextAreaElement>, ValueChangeData>;
}

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaProps>(({
  resize,
  className,
  onChange,
  ...props
}, ref) => {
  const resizeClassName = resize === 'vertical'
    ? styles.textareaVertical
    : resize === 'horizontal'
      ? styles.textareaHorizontal
      : resize === 'none'
        ? styles.textareaNone
        : '';
  return (
    <PlatformTextarea
      {...props}
      ref={ref}
      className={[className, resizeClassName].filter(Boolean).join(' ')}
      onChange={(event) => notifyChange(onChange, event, { value: event.currentTarget.value })}
    />
  );
});
Textarea.displayName = 'GovernanceTextarea';

export interface FieldProps extends Omit<HTMLAttributes<HTMLDivElement>, 'children'> {
  label: ReactNode;
  children: ReactNode;
  required?: boolean;
  disabled?: boolean;
  hint?: ReactNode;
  validationMessage?: ReactNode;
  validationState?: 'none' | 'error' | 'warning' | 'success';
}

export const Field = ({
  label,
  children,
  required,
  disabled,
  hint,
  validationMessage,
  validationState,
  className,
  ...boundaryProps
}: FieldProps) => (
  <div {...boundaryProps} className={styles.fieldBoundary} data-governance-field="true">
    <PlatformField
      label={label}
      required={required}
      disabled={disabled}
      hint={hint}
      error={validationState === 'error' ? validationMessage : undefined}
      className={className}
    >
      {children}
    </PlatformField>
  </div>
);

export interface LabelProps extends React.LabelHTMLAttributes<HTMLLabelElement> {
  required?: boolean;
  weight?: 'regular' | 'semibold';
  size?: 'small' | 'medium' | 'large';
}

export const Label = ({ children, className, required, ...props }: LabelProps) => (
  <label {...props} className={[styles.label, className].filter(Boolean).join(' ')}>
    {children}
    {required ? <span aria-hidden="true"> *</span> : null}
  </label>
);

export interface SliderProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'type'> {
  onChange?: DualChangeHandler<ChangeEvent<HTMLInputElement>, SliderChangeData>;
}

export const Slider = forwardRef<HTMLInputElement, SliderProps>(({ onChange, className, ...props }, ref) => (
  <input
    {...props}
    ref={ref}
    type="range"
    className={[styles.slider, className].filter(Boolean).join(' ')}
    onChange={(event) => notifyChange(onChange, event, { value: event.currentTarget.valueAsNumber })}
  />
));
Slider.displayName = 'GovernanceSlider';

export type SelectTabEvent = SyntheticEvent;
export interface SelectTabData { value: string | number }

export interface TabProps {
  value: string | number;
  children: ReactNode;
  disabled?: boolean;
  icon?: ReactNode;
}

export const Tab = (_props: TabProps) => null;

export interface TabListProps extends Omit<HTMLAttributes<HTMLDivElement>, 'onChange'> {
  selectedValue: string | number;
  onTabSelect?: (event: SelectTabEvent, data: SelectTabData) => void;
  children: ReactNode;
}

export const TabList = ({ selectedValue, onTabSelect, children, className, ...props }: TabListProps) => {
  const tabs = React.Children.toArray(children).flatMap((child) => {
    if (!isValidElement<TabProps>(child)) return [];
    return [{
      id: String(child.props.value),
      label: optionLabel(child.props.children),
      icon: child.props.icon,
      disabled: child.props.disabled,
    }];
  });
  return (
    <div {...props}>
      <PlatformTabs
        tabs={tabs}
        activeTab={String(selectedValue)}
        onChange={(value) => onTabSelect?.({} as SyntheticEvent, { value })}
        ariaLabel={props['aria-label']}
        className={className}
      />
    </div>
  );
};

export interface TextProps extends HTMLAttributes<HTMLElement> {
  as?: ElementType;
  size?: number;
  weight?: 'regular' | 'medium' | 'semibold' | 'bold';
}

export const Text = ({ as: Component = 'span', size, weight, className, ...props }: TextProps) => {
  const sizeClass = size && size >= 700
    ? styles.textHero
    : size && size >= 400
      ? styles.textLarge
      : size && size <= 200
        ? styles.textSmall
        : styles.textMedium;
  return (
    <Component
      {...props}
      className={[
        styles.text,
        sizeClass,
        weight === 'semibold' || weight === 'bold' ? styles.textSemibold : '',
        className,
      ].filter(Boolean).join(' ')}
    />
  );
};

export const Link = ({ as: Component = 'a', ...props }: TextProps & React.AnchorHTMLAttributes<HTMLAnchorElement>) => (
  <Component {...props} />
);

export const ProgressBar = ({
  value = 0,
  max = 1,
  color,
  className,
  ...props
}: Omit<React.ProgressHTMLAttributes<HTMLProgressElement>, 'color'> & { color?: 'success' | 'warning' | 'brand' }) => (
  <progress
    {...props}
    value={value}
    max={max}
    className={[
      styles.progress,
      color === 'success' ? styles.progressSuccess : '',
      color === 'warning' ? styles.progressWarning : '',
      className,
    ].filter(Boolean).join(' ')}
  />
);

export const MessageBar = ({ intent = 'info', children, ...props }: HTMLAttributes<HTMLDivElement> & { intent?: 'info' | 'success' | 'warning' | 'error' }) => (
  <FeedbackBanner {...props} tone={intent}>{children}</FeedbackBanner>
);

export const MessageBarBody = ({ children }: { children: ReactNode }) => <>{children}</>;

type OpenChangeData = { open: boolean };

interface PopoverCompositionProps {
  children: ReactNode;
  open?: boolean;
  onOpenChange?: (event: SyntheticEvent, data: OpenChangeData) => void;
  positioning?: string;
}

interface PopoverTriggerProps { children: ReactNode; disableButtonEnhancement?: boolean }
interface PopoverSurfaceProps extends HTMLAttributes<HTMLDivElement> { children: ReactNode }

export const PopoverTrigger = (_props: PopoverTriggerProps) => null;
export const PopoverSurface = (_props: PopoverSurfaceProps) => null;

export const Popover = ({ children, open, onOpenChange, positioning }: PopoverCompositionProps) => {
  const [internalOpen, setInternalOpen] = useState(false);
  const rootRef = useRef<HTMLSpanElement>(null);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const surfaceId = React.useId();
  const childElements = React.Children.toArray(children).filter(isValidElement) as ReactElement[];
  const trigger = childElements.find((child) => child.type === PopoverTrigger) as ReactElement<PopoverTriggerProps> | undefined;
  const surface = childElements.find((child) => child.type === PopoverSurface) as ReactElement<PopoverSurfaceProps> | undefined;
  const resolvedOpen = open ?? internalOpen;
  const resolvedSurfaceId = surface?.props.id ?? `governance-popover-${surfaceId}`;
  const triggerControl = trigger?.props.children;
  const enhancedTrigger = isValidElement<Record<string, unknown>>(triggerControl)
    ? React.cloneElement(triggerControl, {
        'aria-expanded': resolvedOpen,
        'aria-haspopup': 'dialog',
        'aria-controls': resolvedOpen ? resolvedSurfaceId : undefined,
      })
    : triggerControl;
  const focusTrigger = () => rootRef.current?.querySelector<HTMLElement>(
    'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
  )?.focus();
  const setOpen = (next: boolean) => {
    if (open === undefined) setInternalOpen(next);
    onOpenChange?.({} as SyntheticEvent, { open: next });
  };

  useEffect(() => {
    if (!resolvedOpen) return undefined;
    const focusFrame = window.requestAnimationFrame(() => {
      const focusTarget = surfaceRef.current?.querySelector<HTMLElement>(
        'input:not([disabled]), button:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
      );
      (focusTarget ?? surfaceRef.current)?.focus();
    });
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        setOpen(false);
        window.requestAnimationFrame(focusTrigger);
      }
    };
    const onPointerDown = (event: MouseEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('mousedown', onPointerDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('mousedown', onPointerDown);
    };
  }, [resolvedOpen]);

  return (
    <span ref={rootRef} className={styles.popoverRoot}>
      <span onClick={(event) => !event.defaultPrevented && setOpen(!resolvedOpen)}>{enhancedTrigger}</span>
      {resolvedOpen ? (
        <div
          {...surface?.props}
          id={resolvedSurfaceId}
          ref={surfaceRef}
          role="dialog"
          tabIndex={surface?.props.tabIndex ?? -1}
          data-position={positioning}
          className={[styles.popoverSurface, surface?.props.className].filter(Boolean).join(' ')}
          aria-label={surface?.props['aria-label'] ?? 'Дополнительные параметры'}
        >
          {surface?.props.children}
        </div>
      ) : null}
    </span>
  );
};

const MenuCloseContext = createContext<() => void>(() => undefined);

export const MenuTrigger = PopoverTrigger;
export const MenuPopover = ({ children }: { children: ReactNode }) => <>{children}</>;

export const MenuList = ({ children }: { children: ReactNode }) => {
  const onKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
    const items = Array.from(event.currentTarget.querySelectorAll<HTMLElement>('[role="menuitem"]:not(:disabled)'));
    if (!items.length) return;
    event.preventDefault();
    const index = items.indexOf(document.activeElement as HTMLElement);
    const nextIndex = event.key === 'Home'
      ? 0
      : event.key === 'End'
        ? items.length - 1
        : event.key === 'ArrowDown'
          ? (index + 1 + items.length) % items.length
          : (index - 1 + items.length) % items.length;
    items[nextIndex]?.focus();
  };
  return <div role="menu" className={styles.menuList} onKeyDown={onKeyDown}>{children}</div>;
};

export const MenuItem = ({ children, onClick, disabled }: React.ButtonHTMLAttributes<HTMLButtonElement>) => {
  const close = useContext(MenuCloseContext);
  return (
    <Button
      type="button"
      appearance="subtle"
      role="menuitem"
      tabIndex={-1}
      className={styles.menuItem}
      disabled={disabled}
      onClick={(event) => {
        onClick?.(event);
        if (!event.defaultPrevented) close();
      }}
    >
      {children}
    </Button>
  );
};

export const Menu = ({ children }: { children: ReactNode }) => {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLSpanElement>(null);
  const surfaceId = React.useId();
  const childElements = React.Children.toArray(children).filter(isValidElement) as ReactElement[];
  const trigger = childElements.find((child) => child.type === MenuTrigger) as ReactElement<PopoverTriggerProps> | undefined;
  const surface = childElements.find((child) => child.type === MenuPopover) as ReactElement<{ children: ReactNode }> | undefined;
  const triggerControl = trigger?.props.children;
  const enhancedTrigger = isValidElement<Record<string, unknown>>(triggerControl)
    ? React.cloneElement(triggerControl, {
        'aria-expanded': open,
        'aria-haspopup': 'menu',
        'aria-controls': open ? surfaceId : undefined,
      })
    : triggerControl;
  const focusTrigger = () => rootRef.current?.querySelector<HTMLElement>(
    'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
  )?.focus();
  const closeAndRestoreFocus = () => {
    setOpen(false);
    window.requestAnimationFrame(focusTrigger);
  };

  useEffect(() => {
    if (!open) return undefined;
    const focusFrame = window.requestAnimationFrame(() => {
      rootRef.current?.querySelector<HTMLElement>('[role="menuitem"]:not(:disabled)')?.focus();
    });
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        closeAndRestoreFocus();
      }
    };
    const onPointerDown = (event: MouseEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('mousedown', onPointerDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('mousedown', onPointerDown);
    };
  }, [open]);

  return (
    <span ref={rootRef} className={styles.popoverRoot}>
      <span onClick={(event) => !event.defaultPrevented && setOpen((current) => !current)}>{enhancedTrigger}</span>
      {open ? (
        <div id={surfaceId} className={styles.popoverSurface} aria-label="Действия">
          <MenuCloseContext.Provider value={closeAndRestoreFocus}>
            {surface?.props.children}
          </MenuCloseContext.Provider>
        </div>
      ) : null}
    </span>
  );
};
