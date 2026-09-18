import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { useState } from 'react';
import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { SearchInput } from './SearchInput';
import { SearchInput as ToolbarSearchInput } from './table-toolbar';

const searchInputStyles = readFileSync(join(process.cwd(), 'src/components/SearchInput.module.css'), 'utf8');

const SearchHarness = () => {
  const [value, setValue] = useState('агент проверки качества');
  return (
    <SearchInput
      value={value}
      onChange={setValue}
      aria-label="Поиск агента по очень длинному русскому названию"
    />
  );
};

describe('SearchInput', () => {
  it('is the single search atom exported by the table toolbar', () => {
    expect(ToolbarSearchInput).toBe(SearchInput);
  });

  it('keeps the 8px / 16px / 8px icon and text alignment contract', () => {
    expect(searchInputStyles).toContain('inset-block-start: var(--density-gap);');
    expect(searchInputStyles).toContain('inset-inline-start: var(--density-gap);');
    expect(searchInputStyles).toContain('width: var(--button-icon-size);');
    expect(searchInputStyles).toContain(
      'var(--density-gap) + var(--button-icon-size) + var(--density-gap)',
    );
  });

  it('uses a quiet field edge, a white surface and no shadow', () => {
    expect(searchInputStyles).toContain(
      '--search-input-border: hsl(var(--border-subtle));',
    );
    expect(searchInputStyles).toContain(
      '--search-input-active-border: hsl(var(--border-subtle));',
    );
    expect(searchInputStyles).toContain(
      '--search-input-focus-border: hsl(var(--border-subtle));',
    );
    expect(searchInputStyles).toContain('background-color: hsl(var(--background));');
    expect(searchInputStyles).not.toContain('background-color: hsl(var(--secondary));');
    expect(searchInputStyles).toContain(
      'border-color: var(--search-input-focus-border);',
    );
    expect(searchInputStyles).toContain('outline: none;');
    expect(searchInputStyles).toContain('box-shadow: none;');
    expect(searchInputStyles).not.toContain('--search-input-shadow');
    expect(searchInputStyles).toContain(
      '.wrapperHighlighted:not(:focus-within) .searchInput',
    );
    expect(searchInputStyles).not.toContain('--search-input-focus-ring');
  });

  it('clips the clear-button hover fill inside the field border without shrinking its hit area', () => {
    expect(searchInputStyles).toContain('width: var(--search-height);');
    expect(searchInputStyles).toContain('height: var(--search-height);');
    expect(searchInputStyles).toContain('border: 2px solid transparent;');
    expect(searchInputStyles).toContain('background-clip: padding-box;');
  });

  it('uses the full trailing width and hides the search icon only in extra-narrow containers', () => {
    expect(searchInputStyles).toContain('flex-basis: 240px;');
    expect(searchInputStyles).toContain('min-width: 112px;');
    expect(searchInputStyles).toContain('padding-inline-end: var(--density-gap);');
    expect(searchInputStyles).toContain(
      ".searchWrapper[data-has-value='true'] .searchInput",
    );
    expect(searchInputStyles).toContain('padding-inline-end: var(--search-height);');
    expect(searchInputStyles).toContain('text-overflow: ellipsis;');
    expect(searchInputStyles).toContain('container-name: search-input;');
    expect(searchInputStyles).toContain('@container search-input (max-width: 136px)');
    expect(searchInputStyles).toMatch(/@container search-input[\s\S]*\.searchIcon[\s\S]*display: none;/);
  });

  it('clears the query, keeps focus and connects the clear action to the searchbox', async () => {
    const user = userEvent.setup();
    const { container } = render(<SearchHarness />);
    const input = screen.getByRole('searchbox', {
      name: 'Поиск агента по очень длинному русскому названию',
    }) as HTMLInputElement;
    const clearButton = screen.getByRole('button', { name: 'Очистить поиск' });

    expect(input.value).toBe('агент проверки качества');
    expect(clearButton.getAttribute('aria-controls')).toBe(input.id);
    expect(input.getAttribute('data-search-input-control')).toBe('true');
    const root = input.closest('[data-search-input-root="true"]');
    expect(root).toBeTruthy();
    expect(root?.getAttribute('data-has-value')).toBe('true');
    expect(clearButton.getAttribute('data-search-input-clear')).toBe('true');

    await user.click(clearButton);

    expect(input.value).toBe('');
    expect(document.activeElement).toBe(input);
    expect(root?.getAttribute('data-has-value')).toBe('false');
    expect(screen.queryByRole('button', { name: 'Очистить поиск' })).toBeNull();
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('composes consumer keyboard handling and clears a non-empty value on Escape', () => {
    const onChange = vi.fn();
    const onKeyDown = vi.fn();
    render(<SearchInput value="отчёт" onChange={onChange} onKeyDown={onKeyDown} />);

    fireEvent.keyDown(screen.getByRole('searchbox', { name: 'Поиск...' }), { key: 'Escape' });

    expect(onKeyDown).toHaveBeenCalledTimes(1);
    expect(onChange).toHaveBeenCalledWith('');
  });

  it('respects a prevented keyboard event and mirrors the disabled state to clear', () => {
    const onChange = vi.fn();
    render(
      <SearchInput
        value="не менять"
        onChange={onChange}
        disabled
        onKeyDown={(event) => event.preventDefault()}
      />,
    );

    const input = screen.getByRole('searchbox', { name: 'Поиск...' }) as HTMLInputElement;
    const clearButton = screen.getByRole('button', { name: 'Очистить поиск' }) as HTMLButtonElement;
    fireEvent.keyDown(input, { key: 'Escape' });

    expect(input.disabled).toBe(true);
    expect(clearButton.disabled).toBe(true);
    expect(onChange).not.toHaveBeenCalled();
  });

  it('does not let the clear action mutate a read-only query', () => {
    const onChange = vi.fn();
    render(<SearchInput value="зафиксированный запрос" onChange={onChange} readOnly />);

    const input = screen.getByRole('searchbox', { name: 'Поиск...' }) as HTMLInputElement;
    const clearButton = screen.getByRole('button', { name: 'Очистить поиск' }) as HTMLButtonElement;

    expect(input.readOnly).toBe(true);
    expect(clearButton.disabled).toBe(true);
    fireEvent.click(clearButton);
    expect(onChange).not.toHaveBeenCalled();
  });
});
