import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const chatInputCss = readFileSync(
    join(process.cwd(), 'src/features/chat/components/ChatInput.module.css'),
    'utf8'
);

describe('ChatInput style contracts', () => {
    it('keeps the composer frame identical on hover, active press, and focus', () => {
        expect(chatInputCss).not.toMatch(/\.inputWrapper:(?:hover|active|focus-within)/);
        expect(chatInputCss).not.toContain('--composer-border-color-hover');
        expect(chatInputCss).not.toContain('--composer-border-color-active');
        expect(chatInputCss).not.toContain('--composer-shadow-hover');
    });

    it('keeps selection popovers unclipped at the 720px breakpoint', () => {
        expect(chatInputCss).toMatch(/\.inputWrapper\s*\{[^}]*overflow:\s*visible;/s);
        expect(chatInputCss).not.toMatch(/\.inputWrapper\s*\{[^}]*overflow:\s*hidden;/s);
        expect(chatInputCss).toMatch(
            /@media\s*\(max-width:\s*720px\)[\s\S]*?\.toolbarRow\s*\{[^}]*flex-wrap:\s*wrap;/
        );
    });

    it('shows a visible focus ring on the keyboard-focusable resize separator', () => {
        expect(chatInputCss).toMatch(
            /\.inputResizeHandle:focus-visible\s*\{[^}]*outline:\s*2px\s+solid\s+hsl\(var\(--ring\)\);/s
        );
        expect(chatInputCss).not.toMatch(
            /\.inputResizeHandle:focus-visible\s*\{[^}]*outline:\s*none;/s
        );
    });
});
