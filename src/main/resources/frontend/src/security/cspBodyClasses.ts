const classOwners = new Map<string, Set<symbol>>();

/**
 * Applies a static body class with reference counting. This keeps modal and drag
 * state out of the style attribute while still supporting overlapping owners.
 */
export const acquireBodyClass = (className: string): (() => void) => {
  if (typeof document === 'undefined') return () => undefined;

  const owner = Symbol(className);
  const owners = classOwners.get(className) ?? new Set<symbol>();
  owners.add(owner);
  classOwners.set(className, owners);
  document.body.classList.add(className);

  let released = false;
  return () => {
    if (released) return;
    released = true;
    const currentOwners = classOwners.get(className);
    currentOwners?.delete(owner);
    if (!currentOwners?.size) {
      classOwners.delete(className);
      document.body.classList.remove(className);
    }
  };
};

export const __resetCspBodyClassesForTests = (): void => {
  classOwners.forEach((_, className) => document.body.classList.remove(className));
  classOwners.clear();
};
