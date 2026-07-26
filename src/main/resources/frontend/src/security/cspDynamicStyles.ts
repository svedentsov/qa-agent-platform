import type { CSSProperties } from 'react';

type StyleValue = string | number | null | undefined;
type DynamicStyle = CSSProperties | Record<string, StyleValue>;

interface PendingRule {
  className: string;
  declarations: Array<[string, string]>;
}

const MAX_DYNAMIC_RULES = 20_000;
const CLASS_PREFIX = 'qa-csp-ds-';
const unitlessProperties = new Set([
  'animationIterationCount',
  'aspectRatio',
  'borderImageOutset',
  'borderImageSlice',
  'borderImageWidth',
  'boxFlex',
  'boxFlexGroup',
  'boxOrdinalGroup',
  'columnCount',
  'columns',
  'fillOpacity',
  'flex',
  'flexGrow',
  'flexNegative',
  'flexOrder',
  'flexPositive',
  'flexShrink',
  'floodOpacity',
  'fontWeight',
  'gridArea',
  'gridColumn',
  'gridColumnEnd',
  'gridColumnSpan',
  'gridColumnStart',
  'gridRow',
  'gridRowEnd',
  'gridRowSpan',
  'gridRowStart',
  'lineClamp',
  'lineHeight',
  'opacity',
  'order',
  'orphans',
  'scale',
  'stopOpacity',
  'strokeDasharray',
  'strokeDashoffset',
  'strokeMiterlimit',
  'strokeOpacity',
  'strokeWidth',
  'tabSize',
  'widows',
  'zIndex',
  'zoom',
]);
const classByDeclarationKey = new Map<string, string>();
const declarationKeyByClass = new Map<string, string>();
const declarationsByClass = new Map<string, Array<[string, string]>>();
const insertedClasses = new Set<string>();
const pendingRules: PendingRule[] = [];
let cachedStylesheet: CSSStyleSheet | null = null;
let flushScheduled = false;

const toCssProperty = (property: string): string => {
  if (property.startsWith('--')) return property;
  if (property.startsWith('ms')) {
    return `-ms-${property.slice(2).replace(/[A-Z]/g, (letter) => `-${letter.toLowerCase()}`)}`;
  }
  return property.replace(/[A-Z]/g, (letter) => `-${letter.toLowerCase()}`);
};

const isUnitless = (property: string): boolean => {
  const unprefixed = property.replace(/^(Webkit|Moz|ms|O)/, '');
  const normalized = unprefixed.charAt(0).toLowerCase() + unprefixed.slice(1);
  return unitlessProperties.has(property) || unitlessProperties.has(normalized);
};

const normalizeValue = (property: string, value: StyleValue): string | null => {
  if (value === null || value === undefined || value === '') return null;
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) return null;
    if (value === 0 || property.startsWith('--') || isUnitless(property)) {
      return String(value);
    }
    return `${value}px`;
  }
  return value.trim();
};

const normalizeDeclarations = (style: DynamicStyle | undefined): Array<[string, string]> => {
  if (!style || typeof style !== 'object' || Array.isArray(style)) return [];
  return Object.entries(style).flatMap(([property, rawValue]) => {
    const value = normalizeValue(property, rawValue as StyleValue);
    return value === null ? [] : [[toCssProperty(property), value] as [string, string]];
  });
};

const declarationKey = (declarations: Array<[string, string]>): string => (
  JSON.stringify(declarations)
);

const hash = (value: string): string => {
  let result = 0x811c9dc5;
  for (let index = 0; index < value.length; index += 1) {
    result ^= value.charCodeAt(index);
    result = Math.imul(result, 0x01000193);
  }
  return (result >>> 0).toString(36);
};

const allocateClassName = (key: string): string => {
  const existing = classByDeclarationKey.get(key);
  if (existing) return existing;
  if (classByDeclarationKey.size >= MAX_DYNAMIC_RULES) {
    throw new Error(`CSP dynamic style limit of ${MAX_DYNAMIC_RULES} rules exceeded.`);
  }

  const base = `${CLASS_PREFIX}${hash(key)}`;
  let className = base;
  let suffix = 0;
  while (declarationKeyByClass.has(className) && declarationKeyByClass.get(className) !== key) {
    suffix += 1;
    className = `${base}-${suffix}`;
  }
  classByDeclarationKey.set(key, className);
  declarationKeyByClass.set(className, key);
  return className;
};

const invalidateStylesheet = (): void => {
  cachedStylesheet = null;
  insertedClasses.clear();
  declarationsByClass.forEach((declarations, className) => {
    if (!pendingRules.some((pending) => pending.className === className)) {
      pendingRules.push({ className, declarations });
    }
  });
};

const findWritableStylesheet = (): CSSStyleSheet | null => {
  if (cachedStylesheet) {
    try {
      const ownerNode = (cachedStylesheet as CSSStyleSheet & { ownerNode?: Node | null }).ownerNode;
      if (ownerNode && !ownerNode.isConnected) {
        invalidateStylesheet();
      }
      void cachedStylesheet.cssRules;
      if (cachedStylesheet) return cachedStylesheet;
    } catch {
      invalidateStylesheet();
    }
  }
  if (typeof document === 'undefined') return null;

  const sameOrigin = Array.from(document.styleSheets).find((stylesheet) => {
    try {
      void stylesheet.cssRules;
      const ownerNode = (stylesheet as CSSStyleSheet & { ownerNode?: Node | null }).ownerNode;
      return ownerNode?.isConnected !== false
        && (!stylesheet.href || new URL(stylesheet.href, window.location.href).origin === window.location.origin);
    } catch {
      return false;
    }
  });
  cachedStylesheet = sameOrigin ?? null;
  return cachedStylesheet;
};

const insertRule = (stylesheet: CSSStyleSheet, pending: PendingRule): void => {
  if (insertedClasses.has(pending.className)) return;
  const index = stylesheet.insertRule(`.${pending.className} {}`, stylesheet.cssRules.length);
  const rule = stylesheet.cssRules[index];
  if (!(rule instanceof CSSStyleRule)) {
    stylesheet.deleteRule(index);
    throw new Error('Unable to allocate a CSSStyleRule for CSP dynamic styles.');
  }
  pending.declarations.forEach(([property, value]) => {
    rule.style.setProperty(property, value);
  });
  insertedClasses.add(pending.className);
};

const flushPendingRules = (): void => {
  flushScheduled = false;
  const stylesheet = findWritableStylesheet();
  if (!stylesheet) {
    if (typeof window !== 'undefined' && document.readyState === 'loading') {
      scheduleFlush();
    }
    return;
  }
  while (pendingRules.length > 0) {
    insertRule(stylesheet, pendingRules.shift()!);
  }
};

const scheduleFlush = (): void => {
  if (flushScheduled || typeof window === 'undefined') return;
  flushScheduled = true;
  window.requestAnimationFrame(flushPendingRules);
};

export const cspClassName = (
  style: DynamicStyle | undefined,
  existingClassName?: string | null | false,
): string => {
  const declarations = normalizeDeclarations(style);
  const existing = typeof existingClassName === 'string' ? existingClassName.trim() : '';
  if (declarations.length === 0) return existing;

  const key = declarationKey(declarations);
  const className = allocateClassName(key);
  declarationsByClass.set(className, declarations);
  if (!insertedClasses.has(className) && !pendingRules.some((pending) => pending.className === className)) {
    pendingRules.push({ className, declarations });
  }
  flushPendingRules();
  if (!insertedClasses.has(className)) scheduleFlush();
  return existing ? `${existing} ${className}` : className;
};

export const __resetCspDynamicStylesForTests = (): void => {
  classByDeclarationKey.clear();
  declarationKeyByClass.clear();
  declarationsByClass.clear();
  insertedClasses.clear();
  pendingRules.length = 0;
  cachedStylesheet = null;
  flushScheduled = false;
};
