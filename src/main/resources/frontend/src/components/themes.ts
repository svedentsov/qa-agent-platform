import { Theme } from '../state/useThemeStore';

type Palette = Record<string, string>;

/**
 * @interface ThemeDefinition
 * @description Определяет полную структуру одной темы.
 */
export interface ThemeDefinition {
  key: Theme;
  name: string;
  previewColor: string;
  light: Palette;
  dark: Palette;
}

// Базовая палитра (Default/Zinc)
const defaultLight: Palette = {
    '--background': '0 0% 100%', '--foreground': '240 10% 3.9%', '--card': '0 0% 100%',
    '--card-foreground': '240 10% 3.9%', '--popover': '0 0% 100%', '--popover-foreground': '240 10% 3.9%',
    '--primary': '240 5.9% 10%', '--primary-foreground': '0 0% 98%', '--secondary': '240 4.8% 95.9%',
    '--secondary-foreground': '240 5.9% 10%', '--muted': '240 4.8% 95.9%', '--muted-foreground': '240 3.8% 46.1%',
    '--accent': '240 4.8% 95.9%', '--accent-foreground': '240 5.9% 10%', '--destructive': '0 84.2% 60.2%',
    '--destructive-foreground': '0 0% 98%', '--border': '240 5.9% 90%', '--input': '240 5.9% 90%', '--ring': '240 10% 3.9%',
};
const defaultDark: Palette = {
    '--background': '240 10% 3.9%', '--foreground': '0 0% 98%', '--card': '240 10% 3.9%',
    '--card-foreground': '0 0% 98%', '--popover': '240 10% 3.9%', '--popover-foreground': '0 0% 98%',
    '--primary': '0 0% 98%', '--primary-foreground': '240 5.9% 10%', '--secondary': '240 3.7% 15.9%',
    '--secondary-foreground': '0 0% 98%', '--muted': '240 3.7% 15.9%', '--muted-foreground': '240 5% 64.9%',
    '--accent': '240 3.7% 15.9%', '--accent-foreground': '0 0% 98%', '--destructive': '0 62.8% 30.6%',
    '--destructive-foreground': '0 0% 98%', '--border': '240 3.7% 15.9%', '--input': '240 3.7% 15.9%', '--ring': '240 4.9% 83.9%',
};

/**
 * @description Централизованный каталог всех доступных тем приложения.
 * Каждая тема содержит ключ, отображаемое имя, цвет для превью и палитры.
 * Темы, кроме 'default', могут переопределять только нужные им цвета.
 */
export const themes: Record<Theme, Omit<ThemeDefinition, 'key'>> = {
    default: {
        name: 'По умолчанию', previewColor: 'hsl(240 5.9% 10%)',
        light: defaultLight, dark: defaultDark,
    },
    roseGarden: {
        name: 'Розовый сад', previewColor: 'hsl(4, 87%, 54%)',
        light: { '--primary': '4 87% 54%', '--primary-foreground': '0 0% 100%', '--ring': '4 87% 54%' },
        dark: { '--primary': '4 87% 54%', '--primary-foreground': '0 0% 100%', '--ring': '4 87% 54%' },
    },
    lakeView: {
        name: 'Вид на озеро', previewColor: 'hsl(211, 100%, 21%)',
        light: { '--primary': '211 100% 21%', '--primary-foreground': '0 0% 100%', '--ring': '211 100% 21%' },
        dark: { '--primary': '211 100% 21%', '--primary-foreground': '0 0% 100%', '--ring': '211 100% 21%' },
    },
    sunsetGlow: {
        name: 'Закатное сияние', previewColor: 'hsl(50, 100%, 58%)',
        light: { '--primary': '50 100% 58%', '--primary-foreground': '0 0% 0%', '--ring': '50 100% 58%' },
        dark: { '--primary': '50 100% 58%', '--primary-foreground': '0 0% 0%', '--ring': '50 100% 58%' },
    },
    forestWhisper: {
        name: 'Шепот леса', previewColor: 'hsl(124, 44%, 49%)',
        light: { '--primary': '124 44% 49%', '--primary-foreground': '0 0% 100%', '--ring': '124 44% 49%' },
        dark: { '--primary': '124 44% 49%', '--primary-foreground': '0 0% 100%', '--ring': '124 44% 49%' },
    },
    oceanBreeze: {
        name: 'Океанский бриз', previewColor: 'hsl(198.3 88.5% 43.1%)',
        light: { '--primary': '198.3 88.5% 43.1%', '--primary-foreground': '0 0% 100%', '--ring': '198.3 88.5% 43.1%' },
        dark: { '--primary': '198.3 88.5% 43.1%', '--primary-foreground': '0 0% 100%', '--ring': '198.3 88.5% 43.1%' },
    },
};
