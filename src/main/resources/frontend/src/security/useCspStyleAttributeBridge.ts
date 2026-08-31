import { useId, useLayoutEffect } from 'react';
import {
  cspMutableClassName,
  releaseCspMutableClassName,
} from './cspDynamicStyles';

type StylableElement = HTMLElement | SVGElement;

const isStylableElement = (element: Element): element is StylableElement => (
  element instanceof HTMLElement || element instanceof SVGElement
);

/**
 * Moves style attributes emitted by a third-party widget into the platform's
 * writable stylesheet. Product code should keep using cspClassName directly;
 * this bridge exists for vendor DOM that cannot receive a className adapter.
 * A vendor must remove its styled DOM node when the complete style contract is
 * removed; incremental declarations are merged while that node stays mounted.
 */
export const useCspStyleAttributeBridge = (
  boundarySelector: string,
  globalSelector?: string,
): void => {
  const bridgeId = useId().replace(/:/g, '');

  useLayoutEffect(() => {
    const boundary = document.querySelector(boundarySelector);
    if (!boundary) return undefined;

    interface BridgedStyle {
      key: string;
      className: string;
      declarations: Record<string, string>;
    }

    const bridgedStyles = new Map<Element, BridgedStyle>();
    const suppressedStyleRemovals = new WeakSet<Element>();
    let elementSequence = 0;

    const belongsToBoundary = (element: Element): boolean => (
      boundary.contains(element) || Boolean(globalSelector && element.matches(globalSelector))
    );

    const releaseElement = (element: Element): void => {
      const bridged = bridgedStyles.get(element);
      if (!bridged) return;
      element.classList.remove(bridged.className);
      releaseCspMutableClassName(bridged.key);
      bridgedStyles.delete(element);
    };

    const moveInlineStyleToStylesheet = (element: Element): void => {
      if (!isStylableElement(element) || !element.hasAttribute('style')) return;

      const currentDeclarations: Record<string, string> = {};
      for (let index = 0; index < element.style.length; index += 1) {
        const property = element.style.item(index);
        const value = element.style.getPropertyValue(property).trim();
        if (property && value) currentDeclarations[property] = value;
      }

      let bridged = bridgedStyles.get(element);
      if (!bridged) {
        elementSequence += 1;
        bridged = {
          key: `${bridgeId}:${elementSequence}`,
          className: '',
          declarations: {},
        };
      }
      bridged.declarations = {
        ...bridged.declarations,
        ...currentDeclarations,
      };
      bridged.className = cspMutableClassName(bridged.key, bridged.declarations);
      element.classList.add(bridged.className);
      bridgedStyles.set(element, bridged);

      suppressedStyleRemovals.add(element);
      element.removeAttribute('style');
    };

    const sanitizeTree = (node: Node): void => {
      if (!(node instanceof Element)) return;
      if (belongsToBoundary(node)) moveInlineStyleToStylesheet(node);
      node.querySelectorAll('[style]').forEach((element) => {
        if (belongsToBoundary(element)) moveInlineStyleToStylesheet(element);
      });
    };

    const releaseTree = (node: Node): void => {
      if (!(node instanceof Element)) return;
      releaseElement(node);
      node.querySelectorAll('*').forEach(releaseElement);
    };

    const observer = new MutationObserver((mutations) => {
      const styleMutationTargets = new Set<Element>();
      const addedNodes: Node[] = [];
      const removedNodes: Node[] = [];

      mutations.forEach((mutation) => {
        if (mutation.type === 'attributes') {
          const target = mutation.target;
          if (target instanceof Element) styleMutationTargets.add(target);
          return;
        }
        mutation.addedNodes.forEach(node => addedNodes.push(node));
        mutation.removedNodes.forEach(node => removedNodes.push(node));
      });

      styleMutationTargets.forEach((target) => {
        if (!belongsToBoundary(target)) return;

        if (target.hasAttribute('style')) {
          // A vendor update can arrive in the same batch as the removal that
          // the previous bridge pass emitted. The current attribute wins and
          // gets exactly one fresh suppression marker for its own removal.
          suppressedStyleRemovals.delete(target);
          moveInlineStyleToStylesheet(target);
        } else if (suppressedStyleRemovals.has(target)) {
          suppressedStyleRemovals.delete(target);
        } else {
          releaseElement(target);
        }
      });

      removedNodes.forEach(releaseTree);
      addedNodes.forEach(sanitizeTree);
    });
    observer.observe(document.body, {
      attributes: true,
      attributeFilter: ['style'],
      childList: true,
      subtree: true,
    });

    sanitizeTree(boundary);
    if (globalSelector) {
      document.querySelectorAll(globalSelector).forEach(moveInlineStyleToStylesheet);
    }

    return () => {
      observer.disconnect();
      Array.from(bridgedStyles.keys()).forEach(releaseElement);
    };
  }, [boundarySelector, bridgeId, globalSelector]);
};
