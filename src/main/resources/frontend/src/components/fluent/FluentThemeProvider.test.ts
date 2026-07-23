import { describe, expect, it } from 'vitest';
import { webDarkTheme, webLightTheme } from '@fluentui/react-components';
import { buildFluentTheme } from './FluentThemeProvider';

describe('buildFluentTheme', () => {
  it('keeps the Fluent web palette for the default light and dark modes', () => {
    expect(buildFluentTheme('default', 'light', 0.5).colorBrandBackground)
      .toBe(webLightTheme.colorBrandBackground);
    expect(buildFluentTheme('default', 'dark', 0.5).colorNeutralBackground1)
      .toBe(webDarkTheme.colorNeutralBackground1);
  });

  it('creates branded themes for existing project accents', () => {
    const emeraldTheme = buildFluentTheme('emerald', 'light', 0.5);
    const impulseTheme = buildFluentTheme('impulse', 'light', 0.5);

    expect(emeraldTheme.colorBrandBackground).not.toBe(impulseTheme.colorBrandBackground);
    expect(emeraldTheme.colorBrandBackground).not.toBe(webLightTheme.colorBrandBackground);
  });

  it('maps the project radius without changing Fluent circular controls', () => {
    const square = buildFluentTheme('default', 'light', 0);
    const rounded = buildFluentTheme('default', 'light', 0.75);

    expect(square.borderRadiusMedium).toBe('0');
    expect(rounded.borderRadiusMedium).toBe('0.75rem');
    expect(rounded.borderRadiusCircular).toBe('9999px');
  });

  it('uses a dark foreground on the sunrise brand background', () => {
    expect(buildFluentTheme('sunrise', 'light', 0.5).colorNeutralForegroundOnBrand)
      .toBe('#211900');
  });
});

