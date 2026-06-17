import {
  type TableOfContentsItem,
} from '../../../../components/table-of-contents';

export const EDITOR_SCROLL_CONTAINER_SELECTOR = '[data-knowledge-editor-scroll="true"]';
export const INITIAL_VIEWPORT_RESET_DELAYS_MS = [0, 80, 240, 500, 1_000, 1_800];
export const TOC_ACTIVE_OFFSET = 32;
export const TOC_BOTTOM_EDGE_THRESHOLD = 2;
export const TOC_SCROLL_OFFSET = 24;

const TOC_HEADING_ID_PREFIX = 'knowledge-heading';
const TOC_PRIMARY_HEADING_SELECTOR = 'h1, h2';
const TOC_FALLBACK_HEADING_SELECTOR = 'h1, h2, h3';

export type TocHeadingItem = Omit<TableOfContentsItem, 'level'> & { level: number };

export function resetScrollContainerToStart(scrollContainer: HTMLElement | null): void {
  if (!scrollContainer) {
    return;
  }

  scrollContainer.scrollTo({ left: 0, top: 0 });
  scrollContainer.scrollLeft = 0;
  scrollContainer.scrollTop = 0;
}

export function getTocHeadingElements(scrollContainer: HTMLElement): HTMLHeadingElement[] {
  const contentSurface = getContentSurface(scrollContainer);
  const primaryHeadings = Array.from(
    contentSurface.querySelectorAll<HTMLHeadingElement>(TOC_PRIMARY_HEADING_SELECTOR),
  );

  if (primaryHeadings.length >= 2) {
    return primaryHeadings;
  }

  return Array.from(
    contentSurface.querySelectorAll<HTMLHeadingElement>(TOC_FALLBACK_HEADING_SELECTOR),
  );
}

export function assignHeadingIds(headings: HTMLHeadingElement[]): TocHeadingItem[] {
  const slugCounts = new Map<string, number>();

  return headings
    .map((heading) => {
      const title = heading.textContent?.trim().replace(/\s+/g, ' ') ?? '';
      if (!title) {
        return null;
      }

      const slug = slugifyHeadingTitle(title);
      const nextCount = (slugCounts.get(slug) ?? 0) + 1;
      slugCounts.set(slug, nextCount);

      const id = `${TOC_HEADING_ID_PREFIX}-${slug}${nextCount > 1 ? `-${nextCount}` : ''}`;
      heading.id = id;

      return {
        id,
        level: getHeadingLevel(heading),
        title,
      };
    })
    .filter((heading): heading is TocHeadingItem => heading !== null);
}

export function areTocHeadingsEqual(left: TocHeadingItem[], right: TocHeadingItem[]): boolean {
  if (left.length !== right.length) {
    return false;
  }

  return left.every((heading, index) => {
    const nextHeading = right[index];
    return heading.id === nextHeading.id
      && heading.level === nextHeading.level
      && heading.title === nextHeading.title;
  });
}

function getContentSurface(scrollContainer: HTMLElement): HTMLElement {
  return scrollContainer.querySelector<HTMLElement>('[contenteditable]') ?? scrollContainer;
}

function slugifyHeadingTitle(title: string): string {
  return title
    .trim()
    .toLowerCase()
    .normalize('NFC')
    .replace(/[^\p{L}\p{N}]+/gu, '-')
    .replace(/^-+|-+$/g, '') || 'section';
}

function getHeadingLevel(heading: HTMLHeadingElement): number {
  const level = Number.parseInt(heading.tagName.slice(1), 10);
  return Number.isNaN(level) ? 2 : level;
}
