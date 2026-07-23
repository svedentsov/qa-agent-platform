import { useMemo, useState, type ReactNode } from 'react';
import {
  FluentProvider,
  PortalMountNodeProvider,
  createDarkTheme,
  createLightTheme,
  webDarkTheme,
  webLightTheme,
  type BrandVariants,
  type Theme as FluentTheme,
} from '@fluentui/react-components';
import {
  useThemeStore,
  type ColorMode,
  type Theme as ProjectTheme,
} from '../../state/useThemeStore';

const cobalt: BrandVariants = {
  10: '#061724',
  20: '#082338',
  30: '#0a2e4a',
  40: '#0c3b5e',
  50: '#0e4775',
  60: '#0f548c',
  70: '#115ea3',
  80: '#0f6cbd',
  90: '#2886de',
  100: '#479ef5',
  110: '#62abf5',
  120: '#77b7f7',
  130: '#96c6fa',
  140: '#b4d6fa',
  150: '#cfe4fa',
  160: '#ebf3fc',
};

const emerald: BrandVariants = {
  10: '#031b0d',
  20: '#052d16',
  30: '#07421f',
  40: '#095629',
  50: '#0b6832',
  60: '#0d7439',
  70: '#0f7b3e',
  80: '#107c41',
  90: '#2d8f58',
  100: '#49a16f',
  110: '#63b383',
  120: '#7bc597',
  130: '#94d5aa',
  140: '#afe3bf',
  150: '#caefd4',
  160: '#e5f8ea',
};

const impulse: BrandVariants = {
  10: '#2b0508',
  20: '#46070c',
  30: '#620910',
  40: '#7f0b15',
  50: '#9b0d19',
  60: '#b20e1c',
  70: '#bd0f1e',
  80: '#c50f1f',
  90: '#d33441',
  100: '#df5260',
  110: '#e96c78',
  120: '#f08791',
  130: '#f5a0a8',
  140: '#f9bbc1',
  150: '#fcd4d8',
  160: '#fdecef',
};

const sunrise: BrandVariants = {
  10: '#211900',
  20: '#382b00',
  30: '#503e00',
  40: '#665000',
  50: '#775e00',
  60: '#826700',
  70: '#876b00',
  80: '#8a6d00',
  90: '#a98600',
  100: '#c69f00',
  110: '#dfb91f',
  120: '#efcc4e',
  130: '#f5da77',
  140: '#f9e69d',
  150: '#fcf0c1',
  160: '#fff9e3',
};

const projectBrandVariants: Partial<Record<ProjectTheme, BrandVariants>> = {
  cobalt,
  emerald,
  impulse,
  sunrise,
};

const createRadiusTokens = (radius: number): Partial<FluentTheme> => {
  if (radius <= 0) {
    return {
      borderRadiusSmall: '0',
      borderRadiusMedium: '0',
      borderRadiusLarge: '0',
      borderRadiusXLarge: '0',
      borderRadiusCircular: '9999px',
    };
  }

  return {
    borderRadiusSmall: `${Math.max(0.125, radius * 0.5)}rem`,
    borderRadiusMedium: `${radius}rem`,
    borderRadiusLarge: `${radius * 1.5}rem`,
    borderRadiusXLarge: `${radius * 2}rem`,
    borderRadiusCircular: '9999px',
  };
};

export const buildFluentTheme = (
  projectTheme: ProjectTheme,
  colorMode: ColorMode,
  radius: number,
): FluentTheme => {
  const brand = projectBrandVariants[projectTheme];
  const baseTheme = brand
    ? colorMode === 'dark'
      ? createDarkTheme(brand)
      : createLightTheme(brand)
    : colorMode === 'dark'
      ? webDarkTheme
      : webLightTheme;

  return {
    ...baseTheme,
    ...createRadiusTokens(radius),
    fontFamilyBase: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif',
    ...(projectTheme === 'sunrise'
      ? {
          colorNeutralForegroundOnBrand: '#211900',
          colorNeutralForegroundInverted: colorMode === 'dark' ? '#211900' : baseTheme.colorNeutralForegroundInverted,
        }
      : null),
  };
};

export const FluentThemeProvider = ({
  children,
  className,
}: {
  children: ReactNode;
  className?: string;
}) => {
  const { theme, colorMode, radius } = useThemeStore();
  const [portalMountNode, setPortalMountNode] = useState<HTMLDivElement | null>(null);
  const fluentTheme = useMemo(
    () => buildFluentTheme(theme, colorMode, radius),
    [colorMode, radius, theme],
  );

  return (
    <FluentProvider
      ref={setPortalMountNode}
      theme={fluentTheme}
      className={className}
      style={{
        display: 'flex',
        flex: '1 1 auto',
        width: '100%',
        height: '100%',
        minWidth: 0,
        minHeight: 0,
        position: 'relative',
      }}
    >
      <PortalMountNodeProvider value={portalMountNode ?? undefined}>
        {children}
      </PortalMountNodeProvider>
    </FluentProvider>
  );
};
