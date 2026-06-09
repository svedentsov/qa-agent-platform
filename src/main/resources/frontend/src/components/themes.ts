import type { Theme } from '../state/useThemeStore';

type Palette = Record<string, string>;

export interface ThemeDefinition {
  key: Theme;
  name: string;
  previewColor: string;
  light: Palette;
  dark: Palette;
}

const defaultLight: Palette = {
    '--background': '0 0% 100%', '--foreground': '222.2 84% 4.9%', '--card': '0 0% 100%',
    '--card-foreground': '222.2 84% 4.9%', '--popover': '0 0% 100%', '--popover-foreground': '222.2 84% 4.9%',
    '--primary': '222.2 47.4% 11.2%', '--primary-foreground': '210 40% 98%', '--secondary': '210 40% 96.1%',
    '--secondary-foreground': '222.2 47.4% 11.2%', '--muted': '210 40% 96.1%', '--muted-foreground': '215.4 16.3% 46.9%',
    '--accent': '210 40% 96.1%', '--accent-foreground': '222.2 47.4% 11.2%', '--destructive': '0 84.2% 60.2%',
    '--destructive-foreground': '210 40% 98%', '--border': '0 0% 80.4%', '--border-subtle': '0 0% 80.4%',
    '--border-color': '#cdcdcd', '--input': '0 0% 80.4%', '--ring': '222.2 84% 4.9%',
};
const defaultDark: Palette = {
    '--background': '220 22% 11%', '--foreground': '214 26% 88%', '--card': '220 20% 15%',
    '--card-foreground': '214 24% 86%', '--popover': '220 18% 17%', '--popover-foreground': '214 24% 88%',
    '--primary': '214 72% 68%', '--primary-foreground': '222 24% 10%', '--secondary': '218 17% 20%',
    '--secondary-foreground': '214 22% 84%', '--muted': '218 16% 19%', '--muted-foreground': '215 13% 64%',
    '--accent': '216 18% 23%', '--accent-foreground': '214 24% 88%', '--destructive': '0 61% 58%',
    '--destructive-foreground': '0 0% 98%', '--border': '218 15% 27%', '--border-subtle': 'var(--foreground) / 0.14',
    '--border-color': 'hsl(var(--border))', '--input': '218 15% 24%', '--ring': '214 72% 68%',
};

export const themes: Partial<Record<Theme, Omit<ThemeDefinition, 'key'>>> = {
    default: {
        name: 'По умолчанию', previewColor: 'hsl(222.2, 47.4%, 11.2%)',
        light: defaultLight, dark: defaultDark,
    },
    sunrise: {
        name: 'Восход', previewColor: 'hsl(45, 100%, 51%)',
        light: { '--primary': '45 100% 51%', '--primary-foreground': '240 10% 3.9%', '--ring': '45 100% 51%' },
        dark: { '--primary': '43 88% 65%', '--primary-foreground': '220 24% 10%', '--ring': '43 88% 65%' },
    },
    emerald: {
        name: 'Изумруд', previewColor: 'hsl(142.1, 70.6%, 45.3%)',
        light: { '--primary': '142.1 76.2% 36.3%', '--primary-foreground': '0 0% 100%', '--ring': '142.1 76.2% 36.3%' },
        dark: { '--primary': '151 55% 54%', '--primary-foreground': '220 24% 10%', '--ring': '151 55% 54%' },
    },
    impulse: {
        name: 'Импульс', previewColor: 'hsl(0, 100%, 50%)',
        light: { '--primary': '0 100% 50%', '--primary-foreground': '0 0% 100%', '--ring': '0 100% 50%' },
        dark: { '--primary': '0 72% 66%', '--primary-foreground': '220 24% 10%', '--ring': '0 72% 66%' },
    },
    cobalt: {
        name: 'Кобальт', previewColor: 'hsl(206, 100%, 40%)',
        light: { '--primary': '206 100% 40%', '--primary-foreground': '0 0% 100%', '--ring': '206 100% 40%' },
        dark: { '--primary': '208 76% 64%', '--primary-foreground': '220 24% 10%', '--ring': '208 76% 64%' },
    },
};
